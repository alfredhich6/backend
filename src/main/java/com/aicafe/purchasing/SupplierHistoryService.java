package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupplierHistoryService {
    private final SupplierRepository suppliers;
    private final PurchaseOrderRepository orders;
    private final PurchaseOrderReceiptRepository receipts;
    private final PurchaseOrderReceiptLineRepository receiptLines;
    private final SupplierInvoiceRepository invoices;
    private final SupplierCreditNoteRepository credits;
    private final SupplierPaymentAllocationRepository payments;

    public SupplierHistoryService(SupplierRepository suppliers, PurchaseOrderRepository orders,
            PurchaseOrderReceiptRepository receipts, PurchaseOrderReceiptLineRepository receiptLines,
            SupplierInvoiceRepository invoices, SupplierCreditNoteRepository credits,
            SupplierPaymentAllocationRepository payments) {
        this.suppliers = suppliers;
        this.orders = orders;
        this.receipts = receipts;
        this.receiptLines = receiptLines;
        this.invoices = invoices;
        this.credits = credits;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public List<PurchaseHistoryView> history(UUID supplierId, LocalDate from, LocalDate to, String search) {
        validateRange(from, to);
        if (supplierId != null) requireSupplier(supplierId);
        String term = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        List<PurchaseOrder> found = supplierId == null
            ? orders.findTop500ByOrderByOrderDateDescCreatedAtDesc()
            : orders.findAllBySupplier_IdOrderByOrderDateDesc(supplierId);
        return found.stream()
            .filter(order -> within(order.getOrderDate(), from, to))
            .map(this::historyView)
            .filter(entry -> term.isEmpty() || matches(entry, term))
            .sorted(Comparator.comparing(PurchaseHistoryView::orderDate).reversed()
                .thenComparing(PurchaseHistoryView::createdAt, Comparator.reverseOrder()))
            .limit(500)
            .toList();
    }

    @Transactional(readOnly = true)
    public SupplierPerformanceView performance(UUID supplierId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        Supplier supplier = requireSupplier(supplierId);
        List<PurchaseOrder> supplierOrders = orders.findAllBySupplier_IdOrderByOrderDateDesc(supplierId).stream()
            .filter(order -> within(order.getOrderDate(), from, to)).toList();

        int submitted = 0, cancelled = 0, fullyReceived = 0, partiallyReceived = 0, notReceived = 0;
        int eligibleOnTime = 0, onTime = 0;
        long leadTimeDays = 0;
        int leadTimeCount = 0;
        for (PurchaseOrder order : supplierOrders) {
            if ("DRAFT".equals(order.getStatus())) continue;
            submitted++;
            if ("CANCELLED".equals(order.getStatus())) {
                cancelled++;
                continue;
            }
            boolean any = false;
            boolean all = true;
            for (PurchaseOrderLine line : order.getLines()) {
                BigDecimal received = receiptLines.receivedForOrderLine(line.getId());
                any |= received.signum() > 0;
                all &= received.compareTo(line.getQuantity()) >= 0;
            }
            if (all) fullyReceived++;
            else if (any) partiallyReceived++;
            else notReceived++;

            if (all) {
                List<PurchaseOrderReceipt> orderReceipts = receipts.findByPurchaseOrderIdOrderByReceivedAtDesc(order.getId());
                if (!orderReceipts.isEmpty()) {
                    LocalDate finalReceivedDate = orderReceipts.get(0).getReceivedAt().atZone(ZoneOffset.UTC).toLocalDate();
                    long leadDays = ChronoUnit.DAYS.between(order.getOrderDate(), finalReceivedDate);
                    if (leadDays >= 0) {
                        leadTimeDays += leadDays;
                        leadTimeCount++;
                    }
                    if (order.getExpectedDeliveryDate() != null) {
                        eligibleOnTime++;
                        if (!finalReceivedDate.isAfter(order.getExpectedDeliveryDate())) onTime++;
                    }
                }
            }
        }

        List<SupplierInvoice> supplierInvoices = invoices.findAllBySupplier_IdOrderByInvoiceDateDesc(supplierId).stream()
            .filter(invoice -> within(invoice.getInvoiceDate(), from, to))
            .filter(invoice -> !"DRAFT".equals(invoice.getStatus()) && !"VOID".equals(invoice.getStatus()))
            .toList();
        int matched = 0, pending = 0, discrepancy = 0;
        Map<String, SpendAccumulator> spend = new TreeMap<>();
        for (SupplierInvoice invoice : supplierInvoices) {
            String invoiceStatus = effectiveInvoiceStatus(invoice);
            switch (invoiceStatus) {
                case "MATCHED" -> matched++;
                case "PENDING_RECEIPT" -> pending++;
                case "DISCREPANCY" -> discrepancy++;
                default -> { }
            }
            BigDecimal credit = credits.recordedCreditsForInvoice(invoice.getId());
            BigDecimal paid = payments.totalPaid(invoice.getId());
            BigDecimal net = invoice.getTotalAmount().subtract(credit);
            BigDecimal outstanding = net.subtract(paid);
            spend.computeIfAbsent(invoice.getCurrency(), SpendAccumulator::new)
                .add(invoice.getTotalAmount(), credit, net, paid, outstanding);
        }
        List<CurrencySpendView> spendByCurrency = spend.values().stream().map(SpendAccumulator::view).toList();
        BigDecimal onTimeRate = eligibleOnTime == 0 ? BigDecimal.ZERO.setScale(1)
            : BigDecimal.valueOf(onTime).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(eligibleOnTime), 1, RoundingMode.HALF_UP);
        BigDecimal averageLeadDays = leadTimeCount == 0 ? BigDecimal.ZERO.setScale(1)
            : BigDecimal.valueOf(leadTimeDays).divide(BigDecimal.valueOf(leadTimeCount), 1, RoundingMode.HALF_UP);

        return new SupplierPerformanceView(supplier.getId(), supplier.getName(), from, to,
            submitted, cancelled, fullyReceived, partiallyReceived, notReceived,
            eligibleOnTime, onTime, onTimeRate, averageLeadDays, leadTimeCount,
            supplierInvoices.size(), matched, pending, discrepancy, spendByCurrency);
    }

    private PurchaseHistoryView historyView(PurchaseOrder order) {
        List<HistoryLineView> lines = order.getLines().stream().map(line -> {
            BigDecimal received = receiptLines.receivedForOrderLine(line.getId());
            return new HistoryLineView(line.getId(), line.getDescription(), line.getQuantity(), line.getUnit(),
                line.getUnitPrice(), line.getLineTotal(), received, line.getQuantity().subtract(received).max(BigDecimal.ZERO));
        }).toList();
        List<HistoryReceiptView> receiptViews = receipts.findByPurchaseOrderIdOrderByReceivedAtDesc(order.getId())
            .stream().map(receipt -> new HistoryReceiptView(receipt.getId(), receipt.getReceivedAt(),
                receipt.getReference(), receipt.getNotes(), receipt.getCreatedBy(),
                receipt.getLines().stream().map(line -> new HistoryReceiptLineView(
                    line.getPurchaseOrderLine().getDescription(), line.getReceivedQuantity(),
                    line.getPurchaseOrderLine().getUnit(), line.getInventoryPostingStatus(),
                    line.getInventoryBaseValue(), line.getInventoryBaseCurrency())).toList())).toList();
        List<HistoryInvoiceView> invoiceViews = invoices.findAllByPurchaseOrder_IdOrderByInvoiceDateDesc(order.getId())
            .stream().map(invoice -> {
                BigDecimal credit = credits.recordedCreditsForInvoice(invoice.getId());
                BigDecimal paid = payments.totalPaid(invoice.getId());
                BigDecimal net = invoice.getTotalAmount().subtract(credit);
                List<HistoryCreditView> creditHistory = credits.findAllBySupplierInvoice_IdOrderByCreditDateDesc(invoice.getId())
                    .stream().map(note -> new HistoryCreditView(note.getCreditNoteNumber(), note.getCreditDate(),
                        note.getCurrency(), note.getStatus(), note.getTotalCreditAmount(), note.getNotes())).toList();
                List<HistoryPaymentView> paymentHistory = payments.findAllBySupplierInvoice_IdOrderByPayment_PaymentDateDesc(invoice.getId())
                    .stream().map(allocation -> new HistoryPaymentView(allocation.getPayment().getPaymentDate(),
                        allocation.getPayment().getMethod(), allocation.getAmount(), allocation.getPayment().getReference(),
                        allocation.getPayment().getNotes())).toList();
                return new HistoryInvoiceView(invoice.getId(), invoice.getInvoiceNumber(), invoice.getInvoiceDate(),
                    invoice.getDueDate(), effectiveInvoiceStatus(invoice), invoice.getCurrency(), invoice.getTotalAmount(),
                    credit, net, paid, net.subtract(paid), creditHistory, paymentHistory);
            }).toList();
        BigDecimal total = order.getLines().stream().map(PurchaseOrderLine::getLineTotal)
            .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        boolean any = lines.stream().anyMatch(line -> line.receivedQuantity().signum() > 0);
        boolean all = lines.stream().allMatch(line -> line.outstandingQuantity().signum() == 0);
        String receivingStatus = !any ? "NOT_RECEIVED" : all ? "RECEIVED" : "PARTIALLY_RECEIVED";
        return new PurchaseHistoryView(order.getId(), order.getSupplier().getId(), order.getSupplier().getName(),
            order.getOrderDate(), order.getExpectedDeliveryDate(), order.getCurrency(), order.getStatus(),
            receivingStatus, total, order.getCreatedAt(), order.getCreatedBy(), order.getNotes(),
            lines, receiptViews, invoiceViews);
    }

    private String effectiveInvoiceStatus(SupplierInvoice invoice) {
        if ("DRAFT".equals(invoice.getStatus()) || "VOID".equals(invoice.getStatus())) return invoice.getStatus();
        boolean pending = false;
        for (SupplierInvoiceLine line : invoice.getLines()) {
            if ("DISCREPANCY".equals(line.getMatchStatus())) return "DISCREPANCY";
            if ("PENDING_RECEIPT".equals(line.getMatchStatus())) {
                BigDecimal received = receiptLines.receivedForOrderLine(line.getPurchaseOrderLine().getId());
                BigDecimal cumulative = line.getCumulativeInvoicedQuantity();
                if (cumulative == null || cumulative.compareTo(received) > 0) pending = true;
            }
        }
        return pending ? "PENDING_RECEIPT" : "MATCHED";
    }

    private boolean matches(PurchaseHistoryView entry, String term) {
        if (entry.supplierName().toLowerCase(java.util.Locale.ROOT).contains(term)
                || entry.id().toString().contains(term)
                || entry.status().toLowerCase(java.util.Locale.ROOT).contains(term)) return true;
        if (entry.lines().stream().anyMatch(line -> line.description().toLowerCase(java.util.Locale.ROOT).contains(term))) return true;
        if (entry.receipts().stream().anyMatch(receipt ->
                (receipt.reference() != null && receipt.reference().toLowerCase(java.util.Locale.ROOT).contains(term))
                || receipt.lines().stream().anyMatch(line -> line.description().toLowerCase(java.util.Locale.ROOT).contains(term)))) return true;
        return entry.invoices().stream().anyMatch(invoice -> invoice.invoiceNumber().toLowerCase(java.util.Locale.ROOT).contains(term)
            || invoice.status().toLowerCase(java.util.Locale.ROOT).contains(term));
    }

    private void validateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date cannot be before the start date");
    }
    private boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }
    private Supplier requireSupplier(UUID id) {
        return suppliers.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found"));
    }

    private static class SpendAccumulator {
        private final String currency;
        private BigDecimal invoiced = BigDecimal.ZERO, credits = BigDecimal.ZERO, net = BigDecimal.ZERO;
        private BigDecimal paid = BigDecimal.ZERO, outstanding = BigDecimal.ZERO;
        private SpendAccumulator(String currency) { this.currency = currency; }
        private void add(BigDecimal invoice, BigDecimal credit, BigDecimal net, BigDecimal paid, BigDecimal outstanding) {
            this.invoiced = this.invoiced.add(invoice); this.credits = this.credits.add(credit);
            this.net = this.net.add(net); this.paid = this.paid.add(paid); this.outstanding = this.outstanding.add(outstanding);
        }
        private CurrencySpendView view() {
            return new CurrencySpendView(currency, invoiced, credits, net, paid, outstanding);
        }
    }

    public record HistoryLineView(UUID id, String description, BigDecimal orderedQuantity, String unit,
        BigDecimal unitPrice, BigDecimal lineTotal, BigDecimal receivedQuantity, BigDecimal outstandingQuantity) {}
    public record HistoryReceiptLineView(String description, BigDecimal receivedQuantity, String unit,
        String inventoryPostingStatus, BigDecimal inventoryBaseValue, String inventoryBaseCurrency) {}
    public record HistoryReceiptView(UUID id, java.time.Instant receivedAt, String reference, String notes,
        String createdBy, List<HistoryReceiptLineView> lines) {}
    public record HistoryCreditView(String creditNoteNumber, LocalDate creditDate, String currency,
        String status, BigDecimal amount, String notes) {}
    public record HistoryPaymentView(LocalDate paymentDate, String method, BigDecimal amount,
        String reference, String notes) {}
    public record HistoryInvoiceView(UUID id, String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
        String status, String currency, BigDecimal invoiceTotal, BigDecimal creditedAmount,
        BigDecimal netPayableAmount, BigDecimal paidAmount, BigDecimal outstandingAmount,
        List<HistoryCreditView> credits, List<HistoryPaymentView> payments) {}
    public record PurchaseHistoryView(UUID id, UUID supplierId, String supplierName, LocalDate orderDate,
        LocalDate expectedDeliveryDate, String currency, String status, String receivingStatus,
        BigDecimal totalAmount, java.time.Instant createdAt, String createdBy, String notes,
        List<HistoryLineView> lines, List<HistoryReceiptView> receipts, List<HistoryInvoiceView> invoices) {}
    public record CurrencySpendView(String currency, BigDecimal invoiced, BigDecimal credits,
        BigDecimal netInvoiced, BigDecimal paid, BigDecimal outstanding) {}
    public record SupplierPerformanceView(UUID supplierId, String supplierName, LocalDate from, LocalDate to,
        int submittedOrders, int cancelledOrders, int fullyReceivedOrders, int partiallyReceivedOrders,
        int notReceivedOrders, int deliveriesWithExpectedDate, int onTimeDeliveries, BigDecimal onTimeRatePercent,
        BigDecimal averageLeadTimeDays, int leadTimeSampleCount, int recordedInvoices, int matchedInvoices,
        int pendingReceiptInvoices, int discrepancyInvoices, List<CurrencySpendView> spendByCurrency) {}
}
