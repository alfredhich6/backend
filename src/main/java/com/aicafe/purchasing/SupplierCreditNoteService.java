package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupplierCreditNoteService {
    private final SupplierCreditNoteRepository creditNotes;
    private final SupplierCreditNoteLineRepository creditLines;
    private final SupplierInvoiceRepository invoices;
    private final SupplierInvoiceLineRepository invoiceLines;
    private final PurchaseOrderRepository orders;
    private final com.aicafe.finance.AccountingPurchasingPostingService accountingPostings;

    public SupplierCreditNoteService(SupplierCreditNoteRepository creditNotes,
            SupplierCreditNoteLineRepository creditLines, SupplierInvoiceRepository invoices,
            SupplierInvoiceLineRepository invoiceLines, PurchaseOrderRepository orders,
            com.aicafe.finance.AccountingPurchasingPostingService accountingPostings) {
        this.creditNotes = creditNotes;
        this.creditLines = creditLines;
        this.invoices = invoices;
        this.invoiceLines = invoiceLines;
        this.orders = orders;
        this.accountingPostings = accountingPostings;
    }

    @Transactional(readOnly = true)
    public List<CreditNoteView> list() {
        return creditNotes.findTop200ByOrderByCreatedAtDesc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public CreditNoteView get(UUID id) {
        return view(requireCreditNote(id));
    }

    @Transactional
    public CreditNoteView create(SupplierCreditNoteController.CreditNoteRequest request, String actor) {
        SupplierInvoice invoice = lockInvoice(request.supplierInvoiceId());
        validateRecordedInvoice(invoice);
        validateCreditNumber(invoice, request.creditNoteNumber(), null);
        SupplierCreditNote creditNote = new SupplierCreditNote(invoice, request.creditNoteNumber(),
            request.creditDate(), request.taxCreditAmount(), request.notes(), actor);
        creditNote.replaceLines(toLines(invoice, request.lines()));
        return view(creditNotes.saveAndFlush(creditNote));
    }

    @Transactional
    public CreditNoteView update(UUID id, SupplierCreditNoteController.CreditNoteRequest request) {
        SupplierCreditNote creditNote = requireCreditNote(id);
        if (!"DRAFT".equals(creditNote.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only draft supplier credit notes can be edited");
        SupplierInvoice invoice = lockInvoice(creditNote.getSupplierInvoice().getId());
        if (!invoice.getId().equals(request.supplierInvoiceId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A draft credit note cannot be moved to another supplier invoice");
        validateRecordedInvoice(invoice);
        validateCreditNumber(invoice, request.creditNoteNumber(), creditNote.getId());
        creditNote.updateHeader(request.creditNoteNumber(), request.creditDate(),
            request.taxCreditAmount(), request.notes());
        creditNote.replaceLines(toLines(invoice, request.lines()));
        return view(creditNotes.saveAndFlush(creditNote));
    }

    @Transactional
    public CreditNoteView record(UUID id, String actor) {
        SupplierCreditNote creditNote = requireCreditNote(id);
        SupplierInvoice invoice = lockInvoice(creditNote.getSupplierInvoice().getId());
        if (!"DRAFT".equals(creditNote.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only draft supplier credit notes can be recorded");
        validateRecordedInvoice(invoice);

        if(creditNote.getTaxCreditAmount().signum()>0 && !"RECOVERABLE".equals(invoice.getTaxTreatment()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Tax credit can only reverse recoverable tax recorded on the original supplier invoice. Non-recoverable tax credits require inventory/COGS allocation.");
        BigDecimal previousTax = creditNotes.previouslyCreditedTax(invoice.getId(), creditNote.getId());
        if (previousTax.add(creditNote.getTaxCreditAmount()).compareTo(invoice.getTaxAmount()) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tax credit exceeds the remaining tax amount on the supplier invoice");

        for (SupplierCreditNoteLine line : creditNote.getLines()) {
            SupplierInvoiceLine invoiceLine = line.getSupplierInvoiceLine();
            BigDecimal previousQuantity = creditLines.previouslyCreditedQuantity(invoiceLine.getId(), creditNote.getId());
            BigDecimal previousAmount = creditLines.previouslyCreditedAmount(invoiceLine.getId(), creditNote.getId());
            if (previousQuantity.add(line.getCreditedQuantity()).compareTo(invoiceLine.getQuantity()) > 0)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Credited quantity exceeds the remaining invoiced quantity for: " + line.getDescription());
            if (previousAmount.add(line.getCreditAmount()).compareTo(invoiceLine.getLineTotal()) > 0)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Credit amount exceeds the remaining invoiced line amount for: " + line.getDescription());
            if (line.getCreditedQuantity().signum() > 0 && line.getCreditAmount().signum() <= 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A returned quantity must have a positive monetary credit amount");
        }
        try {
            creditNote.record();
        } catch (IllegalStateException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        SupplierCreditNote saved = creditNotes.saveAndFlush(creditNote);
        accountingPostings.postSupplierCreditNote(saved, actor);
        return view(saved);
    }

    @Transactional
    public CreditNoteView voidDraft(UUID id, String reason) {
        SupplierCreditNote creditNote = requireCreditNote(id);
        try {
            creditNote.voidDraft(reason);
        } catch (IllegalStateException | IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        return view(creditNotes.saveAndFlush(creditNote));
    }

    private SupplierInvoice lockInvoice(UUID invoiceId) {
        SupplierInvoice invoice = invoices.findById(invoiceId).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier invoice not found"));
        if (orders.acquireReceivingWriteLock(invoice.getPurchaseOrder().getId()) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase order not found");
        return invoices.findById(invoiceId).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier invoice not found"));
    }

    private void validateRecordedInvoice(SupplierInvoice invoice) {
        if ("DRAFT".equals(invoice.getStatus()) || "VOID".equals(invoice.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Credit notes can only be issued against recorded supplier invoices");
    }

    private void validateCreditNumber(SupplierInvoice invoice, String number, UUID currentId) {
        creditNotes.findBySupplier_IdAndCreditNoteNumberIgnoreCase(invoice.getSupplier().getId(), number.trim())
            .filter(existing -> currentId == null || !existing.getId().equals(currentId))
            .ifPresent(existing -> { throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This supplier credit note number has already been used for this supplier"); });
    }

    private List<SupplierCreditNoteLine> toLines(SupplierInvoice invoice,
            List<SupplierCreditNoteController.CreditNoteLineRequest> requested) {
        if (requested == null || requested.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one credit note line");
        Set<UUID> seen = new HashSet<>();
        return requested.stream().map(item -> {
            if (!seen.add(item.supplierInvoiceLineId()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An invoice line can appear only once per credit note");
            SupplierInvoiceLine invoiceLine = invoice.getLines().stream()
                .filter(line -> line.getId().equals(item.supplierInvoiceLineId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Credit note line does not belong to the selected supplier invoice"));
            if (item.creditedQuantity().signum() == 0 && item.creditAmount().signum() == 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each credit note line must contain a quantity or monetary credit");
            return new SupplierCreditNoteLine(invoiceLine, item.creditedQuantity(), item.creditAmount());
        }).toList();
    }

    private SupplierCreditNote requireCreditNote(UUID id) {
        return creditNotes.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier credit note not found"));
    }

    private CreditNoteView view(SupplierCreditNote creditNote) {
        List<CreditNoteLineView> lines = creditNote.getLines().stream().map(line -> {
            SupplierInvoiceLine invoiceLine = line.getSupplierInvoiceLine();
            BigDecimal previousQuantity = creditLines.previouslyCreditedQuantity(invoiceLine.getId(), creditNote.getId());
            BigDecimal previousAmount = creditLines.previouslyCreditedAmount(invoiceLine.getId(), creditNote.getId());
            return new CreditNoteLineView(line.getId(), invoiceLine.getId(), line.getDescription(), line.getUnit(),
                invoiceLine.getQuantity(), invoiceLine.getLineTotal(), previousQuantity, previousAmount,
                line.getCreditedQuantity(), line.getCreditAmount());
        }).toList();
        BigDecimal priorCredits = creditNotes.recordedCreditsForInvoice(creditNote.getSupplierInvoice().getId());
        return new CreditNoteView(creditNote.getId(), creditNote.getSupplier().getId(), creditNote.getSupplier().getName(),
            creditNote.getSupplierInvoice().getId(), creditNote.getSupplierInvoice().getInvoiceNumber(),
            creditNote.getCreditNoteNumber(), creditNote.getCreditDate(), creditNote.getCurrency(),
            creditNote.getStatus(), creditNote.getTaxCreditAmount(), creditNote.getTotalCreditAmount(),
            priorCredits, creditNote.getNotes(), creditNote.getVoidReason(), creditNote.getCreatedAt(),
            creditNote.getUpdatedAt(), creditNote.getCreatedBy(), creditNote.getRecordedAt(), lines);
    }

    public record CreditNoteLineView(UUID id, UUID supplierInvoiceLineId, String description, String unit,
            BigDecimal originalInvoicedQuantity, BigDecimal originalLineAmount,
            BigDecimal previouslyCreditedQuantity, BigDecimal previouslyCreditedAmount,
            BigDecimal creditedQuantity, BigDecimal creditAmount) {}

    public record CreditNoteView(UUID id, UUID supplierId, String supplierName, UUID supplierInvoiceId,
            String supplierInvoiceNumber, String creditNoteNumber, java.time.LocalDate creditDate,
            String currency, String status, BigDecimal taxCreditAmount, BigDecimal totalCreditAmount,
            BigDecimal recordedCreditsForInvoice, String notes, String voidReason, java.time.Instant createdAt,
            java.time.Instant updatedAt, String createdBy, java.time.Instant recordedAt,
            List<CreditNoteLineView> lines) {}
}
