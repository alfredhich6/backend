package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupplierInvoiceService {
    private final SupplierInvoiceRepository invoices;
    private final SupplierInvoiceLineRepository invoiceLines;
    private final PurchaseOrderRepository orders;
    private final PurchaseOrderReceiptLineRepository receiptLines;
    private final SupplierCreditNoteRepository creditNotes;
    private final SupplierCreditNoteLineRepository creditNoteLines;
    private final SupplierPaymentAllocationRepository paymentAllocations;
    private final com.aicafe.finance.AccountingPurchasingPostingService accountingPostings;

    public SupplierInvoiceService(SupplierInvoiceRepository invoices, SupplierInvoiceLineRepository invoiceLines,
            PurchaseOrderRepository orders, PurchaseOrderReceiptLineRepository receiptLines,
            SupplierCreditNoteRepository creditNotes, SupplierCreditNoteLineRepository creditNoteLines,
            SupplierPaymentAllocationRepository paymentAllocations,
            com.aicafe.finance.AccountingPurchasingPostingService accountingPostings) {
        this.invoices = invoices;
        this.invoiceLines = invoiceLines;
        this.orders = orders;
        this.receiptLines = receiptLines;
        this.creditNotes = creditNotes;
        this.creditNoteLines = creditNoteLines;
        this.paymentAllocations = paymentAllocations;
        this.accountingPostings = accountingPostings;
    }

    @Transactional(readOnly = true)
    public List<InvoiceView> list() {
        return invoices.findTop200ByOrderByCreatedAtDesc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public InvoiceView get(UUID id) {
        return view(requireInvoice(id));
    }

    @Transactional
    public InvoiceView create(SupplierInvoiceController.InvoiceRequest request, String actor) {
        PurchaseOrder order = lockOrder(request.purchaseOrderId());
        validateOrder(order);
        validateDates(request.invoiceDate(), request.dueDate());
        validateInvoiceNumber(order, request.invoiceNumber(), null);
        SupplierInvoice invoice = new SupplierInvoice(order, request.invoiceNumber(), request.invoiceDate(),
            request.dueDate(), request.taxAmount(), normalizedTaxTreatment(request.taxAmount(), request.taxTreatment()), request.notes(), actor);
        invoice.replaceLines(toLines(order, request.lines()));
        return view(invoices.saveAndFlush(invoice));
    }

    @Transactional
    public InvoiceView update(UUID id, SupplierInvoiceController.InvoiceRequest request) {
        SupplierInvoice invoice = requireInvoice(id);
        if (!"DRAFT".equals(invoice.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only draft supplier invoices can be edited");
        PurchaseOrder order = lockOrder(invoice.getPurchaseOrder().getId());
        if (!order.getId().equals(request.purchaseOrderId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A draft invoice cannot be moved to another purchase order");
        validateOrder(order);
        validateDates(request.invoiceDate(), request.dueDate());
        validateInvoiceNumber(order, request.invoiceNumber(), invoice.getId());
        invoice.updateHeader(request.invoiceNumber(), request.invoiceDate(), request.dueDate(),
            request.taxAmount(), normalizedTaxTreatment(request.taxAmount(), request.taxTreatment()), request.notes());
        invoice.replaceLines(toLines(order, request.lines()));
        return view(invoices.saveAndFlush(invoice));
    }

    @Transactional
    public InvoiceView record(UUID id, String actor) {
        SupplierInvoice invoice = requireInvoice(id);
        PurchaseOrder order = lockOrder(invoice.getPurchaseOrder().getId());
        if (!"DRAFT".equals(invoice.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only draft supplier invoices can be recorded");
        validateOrder(order);
        boolean hasDiscrepancy = false;
        boolean pendingReceipt = false;
        for (SupplierInvoiceLine line : invoice.getLines()) {
            PurchaseOrderLine orderLine = line.getPurchaseOrderLine();
            BigDecimal received = receiptLines.receivedForOrderLine(orderLine.getId());
            BigDecimal previouslyInvoiced = invoiceLines.previouslyInvoicedForOrderLine(orderLine.getId(), invoice.getId());
            line.evaluate(received, previouslyInvoiced, orderLine.getQuantity(), orderLine.getUnitPrice());
            if ("DISCREPANCY".equals(line.getMatchStatus())) hasDiscrepancy = true;
            if ("PENDING_RECEIPT".equals(line.getMatchStatus())) pendingReceipt = true;
        }
        try {
            invoice.record(hasDiscrepancy, pendingReceipt);
        } catch (IllegalStateException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        SupplierInvoice saved = invoices.saveAndFlush(invoice);
        accountingPostings.postSupplierInvoice(saved, actor);
        return view(saved);
    }

    @Transactional
    public InvoiceView voidDraft(UUID id, String reason) {
        SupplierInvoice invoice = requireInvoice(id);
        try {
            invoice.voidDraft(reason);
        } catch (IllegalStateException | IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        return view(invoices.saveAndFlush(invoice));
    }

    private PurchaseOrder lockOrder(UUID id) {
        if (orders.acquireReceivingWriteLock(id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase order not found");
        return orders.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase order not found"));
    }

    private void validateOrder(PurchaseOrder order) {
        if (!"ORDERED".equals(order.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier invoices can only be matched to submitted purchase orders");
    }

    private String normalizedTaxTreatment(BigDecimal taxAmount, String requested) {
        BigDecimal tax = taxAmount == null ? BigDecimal.ZERO : taxAmount.setScale(2, RoundingMode.HALF_UP);
        String treatment = requested == null || requested.isBlank()
            ? (tax.signum() == 0 ? "NONE" : "UNSPECIFIED") : requested.trim().toUpperCase(java.util.Locale.ROOT);
        if (tax.signum() == 0 && !"NONE".equals(treatment))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A zero-tax supplier invoice must use tax treatment NONE");
        if (tax.signum() > 0 && !List.of("RECOVERABLE", "NON_RECOVERABLE").contains(treatment))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A tax-bearing supplier invoice requires explicit RECOVERABLE or NON_RECOVERABLE treatment");
        return treatment;
    }

    private void validateDates(LocalDate invoiceDate, LocalDate dueDate) {
        if (dueDate != null && dueDate.isBefore(invoiceDate))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invoice due date cannot be before its invoice date");
    }

    private void validateInvoiceNumber(PurchaseOrder order, String invoiceNumber, UUID currentId) {
        invoices.findBySupplier_IdAndInvoiceNumberIgnoreCase(order.getSupplier().getId(), invoiceNumber.trim())
            .filter(existing -> currentId == null || !existing.getId().equals(currentId))
            .ifPresent(existing -> { throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This supplier invoice number has already been used for this supplier"); });
    }

    private List<SupplierInvoiceLine> toLines(PurchaseOrder order,
            List<SupplierInvoiceController.InvoiceLineRequest> requestedLines) {
        if (requestedLines == null || requestedLines.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one invoice line");
        Set<UUID> seen = new HashSet<>();
        return requestedLines.stream().map(request -> {
            if (!seen.add(request.purchaseOrderLineId()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A purchase-order line can appear only once on an invoice");
            PurchaseOrderLine orderLine = order.getLines().stream()
                .filter(line -> line.getId().equals(request.purchaseOrderLineId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invoice line does not belong to the selected purchase order"));
            return new SupplierInvoiceLine(orderLine, request.quantity(), request.unitPrice());
        }).toList();
    }

    private SupplierInvoice requireInvoice(UUID id) {
        return invoices.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier invoice not found"));
    }

    private InvoiceView view(SupplierInvoice invoice) {
        List<InvoiceLineView> lines = invoice.getLines().stream().map(line -> {
            PurchaseOrderLine orderLine = line.getPurchaseOrderLine();
            BigDecimal currentReceived = receiptLines.receivedForOrderLine(orderLine.getId());
            BigDecimal previous = line.getPreviouslyInvoicedQuantity() == null
                ? invoiceLines.previouslyInvoicedForOrderLine(orderLine.getId(), invoice.getId())
                : line.getPreviouslyInvoicedQuantity();
            BigDecimal cumulative = line.getCumulativeInvoicedQuantity() == null
                ? previous.add(line.getQuantity()) : line.getCumulativeInvoicedQuantity();
            String matchStatus = line.getMatchStatus();
            String matchNote = line.getMatchNote();
            if ("PENDING_RECEIPT".equals(matchStatus) && cumulative.compareTo(currentReceived) <= 0) {
                matchStatus = "MATCHED";
                matchNote = "The later delivery has now covered the invoiced quantity; quantity and price match.";
            } else if ("PENDING_RECEIPT".equals(matchStatus)) {
                matchNote = "Cumulative invoiced quantity " + cumulative + " " + line.getUnit()
                    + " is higher than the quantity received so far (" + currentReceived + " " + line.getUnit() + ").";
            }
            BigDecimal creditedQuantity = creditNoteLines.recordedCreditedQuantity(line.getId());
            BigDecimal creditedAmount = creditNoteLines.recordedCreditedAmount(line.getId());
            BigDecimal remainingCreditableQuantity = line.getQuantity().subtract(creditedQuantity).max(BigDecimal.ZERO);
            BigDecimal remainingCreditableAmount = line.getLineTotal().subtract(creditedAmount).max(BigDecimal.ZERO);
            return new InvoiceLineView(line.getId(), orderLine.getId(), line.getLineNumber(),
                line.getDescription(), line.getQuantity(), line.getUnit(), line.getUnitPrice(), line.getLineTotal(),
                currentReceived, line.getReceivedQuantityAtRecord(), previous, cumulative,
                creditedQuantity, creditedAmount, remainingCreditableQuantity, remainingCreditableAmount,
                matchStatus, matchNote);
        }).toList();
        String effectiveStatus = invoice.getStatus();
        if (!"DRAFT".equals(effectiveStatus) && !"VOID".equals(effectiveStatus)) {
            if (lines.stream().anyMatch(line -> "DISCREPANCY".equals(line.matchStatus()))) effectiveStatus = "DISCREPANCY";
            else if (lines.stream().anyMatch(line -> "PENDING_RECEIPT".equals(line.matchStatus()))) effectiveStatus = "PENDING_RECEIPT";
            else effectiveStatus = "MATCHED";
        }
        BigDecimal creditedAmount = creditNotes.recordedCreditsForInvoice(invoice.getId());
        BigDecimal netPayableAmount = invoice.getTotalAmount().subtract(creditedAmount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal paidAmount = paymentAllocations.totalPaid(invoice.getId());
        BigDecimal outstandingAmount = netPayableAmount.subtract(paidAmount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal creditedTaxAmount = creditNotes.recordedTaxCreditsForInvoice(invoice.getId());
        BigDecimal remainingCreditableTax = invoice.getTaxAmount().subtract(creditedTaxAmount).max(BigDecimal.ZERO);
        return new InvoiceView(invoice.getId(), invoice.getSupplier().getId(), invoice.getSupplier().getName(),
            invoice.getPurchaseOrder().getId(), invoice.getPurchaseOrder().getOrderDate(),
            invoice.getInvoiceNumber(), invoice.getInvoiceDate(), invoice.getDueDate(), invoice.getCurrency(),
            effectiveStatus, invoice.getSubtotal(), invoice.getTaxAmount(), invoice.getTaxTreatment(), invoice.getTotalAmount(),
            creditedAmount, netPayableAmount, paidAmount, outstandingAmount, creditedTaxAmount, remainingCreditableTax, invoice.getNotes(), invoice.getVoidReason(),
            invoice.getCreatedAt(), invoice.getUpdatedAt(), invoice.getCreatedBy(), invoice.getRecordedAt(), lines);
    }

    public record InvoiceLineView(UUID id, UUID purchaseOrderLineId, int lineNumber, String description,
            BigDecimal quantity, String unit, BigDecimal unitPrice, BigDecimal lineTotal,
            BigDecimal currentlyReceivedQuantity, BigDecimal receivedQuantityAtRecord,
            BigDecimal previouslyInvoicedQuantity, BigDecimal cumulativeInvoicedQuantity,
            BigDecimal creditedQuantity, BigDecimal creditedAmount, BigDecimal remainingCreditableQuantity,
            BigDecimal remainingCreditableAmount, String matchStatus, String matchNote) {}

    public record InvoiceView(UUID id, UUID supplierId, String supplierName, UUID purchaseOrderId,
            LocalDate purchaseOrderDate, String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
            String currency, String status, BigDecimal subtotal, BigDecimal taxAmount, String taxTreatment, BigDecimal totalAmount,
            BigDecimal creditedAmount, BigDecimal netPayableAmount, BigDecimal paidAmount, BigDecimal outstandingAmount,
            BigDecimal creditedTaxAmount,
            BigDecimal remainingCreditableTax, String notes, String voidReason, Instant createdAt, Instant updatedAt, String createdBy,
            Instant recordedAt, List<InvoiceLineView> lines) {}
}
