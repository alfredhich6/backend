package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;\nimport com.aicafe.finance.AccountingPurchasingPostingService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupplierPaymentService {
    private final SupplierPaymentRepository payments;
    private final SupplierPaymentAllocationRepository allocations;
    private final SupplierInvoiceRepository invoices;
    private final SupplierCreditNoteRepository credits;
    private final PurchaseOrderRepository orders;\n    private final AccountingPurchasingPostingService accountingPosting;

    public SupplierPaymentService(SupplierPaymentRepository payments,
            SupplierPaymentAllocationRepository allocations, SupplierInvoiceRepository invoices,
            SupplierCreditNoteRepository credits, PurchaseOrderRepository orders,\n            AccountingPurchasingPostingService accountingPosting) {
        this.payments = payments;
        this.allocations = allocations;
        this.invoices = invoices;
        this.credits = credits;
        this.orders = orders;\n        this.accountingPosting = accountingPosting;
    }

    @Transactional(readOnly = true)
    public List<PaymentView> list() {
        return payments.findTop200ByOrderByRecordedAtDesc().stream().map(this::view).toList();
    }

    @Transactional
    public PaymentView record(SupplierPaymentController.PaymentRequest request, String actor) {
        if (request.allocations() == null || request.allocations().isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Allocate the payment to at least one supplier invoice");
        String fingerprint = fingerprint(request);
        SupplierPayment existing = payments.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) {
            if (!existing.getPayloadFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment request key was already used with different payment details");
            return view(existing);
        }
        Set<UUID> seen = new HashSet<>();
        List<UUID> invoiceIds = request.allocations().stream().map(SupplierPaymentController.AllocationRequest::supplierInvoiceId).toList();
        if (invoiceIds.stream().anyMatch(id -> !seen.add(id)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each supplier invoice can appear only once in a payment");

        List<SupplierInvoice> initial = invoiceIds.stream().map(this::requireInvoice).toList();
        initial.stream().map(invoice -> invoice.getPurchaseOrder().getId()).distinct()
            .sorted(Comparator.comparing(UUID::toString)).forEach(id -> {
                if (orders.acquireReceivingWriteLock(id) == 0)
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase order not found");
            });
        existing = payments.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) {
            if (!existing.getPayloadFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment request key was already used with different payment details");
            return view(existing);
        }
        List<SupplierInvoice> lockedInvoices = invoiceIds.stream().map(this::requireInvoice).toList();

        Supplier first = lockedInvoices.get(0).getSupplier();
        String currency = lockedInvoices.get(0).getCurrency();
        BigDecimal total = BigDecimal.ZERO;
        List<SupplierPaymentAllocation> paymentLines = new ArrayList<>();
        for (int i = 0; i < lockedInvoices.size(); i++) {
            SupplierInvoice invoice = lockedInvoices.get(i);
            SupplierPaymentController.AllocationRequest allocation = request.allocations().get(i);
            if (!invoice.getSupplier().getId().equals(first.getId()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A supplier payment can only be allocated to invoices from one supplier");
            if (!invoice.getCurrency().equals(currency))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A supplier payment cannot mix invoice currencies; no exchange rate is inferred");
            if ("DRAFT".equals(invoice.getStatus()) || "VOID".equals(invoice.getStatus()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Payments can only be allocated to recorded supplier invoices");
            if (allocation.amount().signum() <= 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each payment allocation must be greater than zero");

            BigDecimal credited = credits.recordedCreditsForInvoice(invoice.getId());
            BigDecimal paid = allocations.totalPaid(invoice.getId());
            BigDecimal outstanding = invoice.getTotalAmount().subtract(credited).subtract(paid);
            if (allocation.amount().compareTo(outstanding) > 0)
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Payment allocation exceeds the outstanding balance for supplier invoice " + invoice.getInvoiceNumber());
            total = total.add(allocation.amount());
            paymentLines.add(new SupplierPaymentAllocation(invoice, allocation.amount()));
        }
        total = total.setScale(2, java.math.RoundingMode.HALF_UP);
        SupplierPayment payment = new SupplierPayment(first, request.paymentDate(), currency,
            request.method(), total, request.reference(), request.notes(), actor, request.requestKey().trim(), fingerprint);
        try {
            payment.addAllocations(paymentLines);
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, failure.getMessage(), failure);
        }
        SupplierPayment saved = payments.saveAndFlush(payment);\n        accountingPosting.postSupplierPayment(saved, actor);\n        return view(saved);
    }

    @Transactional(readOnly = true)
    public PayablesView payables(LocalDate asOfDate) {
        if (asOfDate == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An as-of date is required for accounts-payable aging");
        Map<String, AgingAccumulator> grouped = new TreeMap<>();
        List<PayableInvoiceView> details = new ArrayList<>();
        List<SupplierInvoice> recorded = invoices.findAllByStatusNotInOrderByDueDateAscInvoiceDateAsc(List.of("DRAFT", "VOID"));
        for (SupplierInvoice invoice : recorded) {
            BigDecimal credited = credits.recordedCreditsForInvoice(invoice.getId());
            BigDecimal paid = allocations.totalPaid(invoice.getId());
            BigDecimal netPayable = invoice.getTotalAmount().subtract(credited);
            BigDecimal outstanding = netPayable.subtract(paid);
            if (outstanding.signum() == 0) continue;

            String bucket;
            Long overdueDays = null;
            if (outstanding.signum() < 0) {
                bucket = "SUPPLIER_CREDIT";
            } else if (invoice.getDueDate() == null) {
                bucket = "NO_DUE_DATE";
            } else {
                long days = ChronoUnit.DAYS.between(invoice.getDueDate(), asOfDate);
                overdueDays = Math.max(0, days);
                if (days <= 0) bucket = "CURRENT";
                else if (days <= 30) bucket = "DAYS_1_30";
                else if (days <= 60) bucket = "DAYS_31_60";
                else if (days <= 90) bucket = "DAYS_61_90";
                else bucket = "OVER_90_DAYS";
            }

            PayableInvoiceView detail = new PayableInvoiceView(invoice.getId(), invoice.getSupplier().getId(),
                invoice.getSupplier().getName(), invoice.getInvoiceNumber(), invoice.getInvoiceDate(),
                invoice.getDueDate(), invoice.getCurrency(), invoice.getStatus(), invoice.getTotalAmount(),
                credited, netPayable, paid, outstanding, overdueDays, bucket);
            details.add(detail);
            grouped.computeIfAbsent(invoice.getCurrency(), ignored -> new AgingAccumulator(invoice.getCurrency()))
                .add(bucket, outstanding);
        }
        details.sort(Comparator.comparing(PayableInvoiceView::currency)
            .thenComparing(PayableInvoiceView::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(PayableInvoiceView::supplierName)
            .thenComparing(PayableInvoiceView::invoiceNumber));
        return new PayablesView(asOfDate, List.copyOf(grouped.values().stream().map(a -> a.view(
            details.stream().filter(d -> d.currency().equals(a.currency)).toList())).toList()));
    }

    private String fingerprint(SupplierPaymentController.PaymentRequest request) {
        StringBuilder canonical = new StringBuilder();
        appendField(canonical, request.paymentDate().toString());
        appendField(canonical, request.method());
        appendField(canonical, request.reference());
        appendField(canonical, request.notes());
        request.allocations().stream()
            .sorted(Comparator.comparing(line -> line.supplierInvoiceId().toString()))
            .forEach(line -> {
                appendField(canonical, line.supplierInvoiceId().toString());
                appendField(canonical, line.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            });
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private void appendField(StringBuilder target, String value) {
        String safe = value == null ? "" : value;
        target.append(safe.length()).append(':').append(safe);
    }

    private SupplierInvoice requireInvoice(UUID id) {
        return invoices.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier invoice not found"));
    }

    private PaymentView view(SupplierPayment payment) {
        List<PaymentAllocationView> lines = payment.getAllocations().stream().map(line -> {
            SupplierInvoice invoice = line.getSupplierInvoice();
            return new PaymentAllocationView(invoice.getId(), invoice.getInvoiceNumber(),
                invoice.getInvoiceDate(), invoice.getDueDate(), line.getAmount());
        }).toList();
        return new PaymentView(payment.getId(), payment.getSupplier().getId(), payment.getSupplier().getName(),
            payment.getPaymentDate(), payment.getCurrency(), payment.getMethod(), payment.getAmount(),
            payment.getReference(), payment.getNotes(), payment.getRecordedAt(), payment.getRecordedBy(), lines);
    }

    private static class AgingAccumulator {
        private final String currency;
        private BigDecimal current = BigDecimal.ZERO;
        private BigDecimal days1To30 = BigDecimal.ZERO;
        private BigDecimal days31To60 = BigDecimal.ZERO;
        private BigDecimal days61To90 = BigDecimal.ZERO;
        private BigDecimal over90 = BigDecimal.ZERO;
        private BigDecimal noDueDate = BigDecimal.ZERO;
        private BigDecimal supplierCredit = BigDecimal.ZERO;
        private AgingAccumulator(String currency) { this.currency = currency; }
        private void add(String bucket, BigDecimal amount) {
            switch (bucket) {
                case "CURRENT" -> current = current.add(amount);
                case "DAYS_1_30" -> days1To30 = days1To30.add(amount);
                case "DAYS_31_60" -> days31To60 = days31To60.add(amount);
                case "DAYS_61_90" -> days61To90 = days61To90.add(amount);
                case "OVER_90_DAYS" -> over90 = over90.add(amount);
                case "NO_DUE_DATE" -> noDueDate = noDueDate.add(amount);
                case "SUPPLIER_CREDIT" -> supplierCredit = supplierCredit.add(amount.abs());
                default -> throw new IllegalArgumentException("Unknown payable aging bucket " + bucket);
            }
        }
        private CurrencyPayablesView view(List<PayableInvoiceView> invoices) {
            BigDecimal totalPayable = current.add(days1To30).add(days31To60).add(days61To90).add(over90).add(noDueDate);
            return new CurrencyPayablesView(currency, current, days1To30, days31To60, days61To90,
                over90, noDueDate, supplierCredit, totalPayable, invoices);
        }
    }

    public record PaymentAllocationView(UUID supplierInvoiceId, String invoiceNumber,
        LocalDate invoiceDate, LocalDate dueDate, BigDecimal amount) {}
    public record PaymentView(UUID id, UUID supplierId, String supplierName, LocalDate paymentDate,
        String currency, String method, BigDecimal amount, String reference, String notes,
        java.time.Instant recordedAt, String recordedBy, List<PaymentAllocationView> allocations) {}
    public record PayableInvoiceView(UUID supplierInvoiceId, UUID supplierId, String supplierName,
        String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, String currency, String invoiceStatus,
        BigDecimal invoiceTotal, BigDecimal creditedAmount, BigDecimal netPayableAmount, BigDecimal paidAmount,
        BigDecimal outstandingAmount, Long overdueDays, String agingBucket) {}
    public record CurrencyPayablesView(String currency, BigDecimal current, BigDecimal days1To30,
        BigDecimal days31To60, BigDecimal days61To90, BigDecimal over90Days, BigDecimal noDueDate,
        BigDecimal supplierCredit, BigDecimal totalPayable, List<PayableInvoiceView> invoices) {}
    public record PayablesView(LocalDate asOfDate, List<CurrencyPayablesView> currencies) {}
}
