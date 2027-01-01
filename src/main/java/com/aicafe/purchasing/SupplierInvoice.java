package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "supplier_invoices", uniqueConstraints = @UniqueConstraint(
    name = "uq_supplier_invoice_number", columnNames = {"supplier_id", "invoice_number"}))
public class SupplierInvoice {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    private PurchaseOrder purchaseOrder;
    @Column(name = "invoice_number", nullable = false, length = 120)
    private String invoiceNumber;
    @Column(name = "invoice_date", nullable = false)
    private LocalDate invoiceDate;
    @Column(name = "due_date")
    private LocalDate dueDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, length = 24)
    private String status;
    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal subtotal;
    @Column(name = "tax_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxAmount;
    @Column(name = "tax_treatment", nullable = false, length = 24)
    private String taxTreatment;
    @Column(name = "total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalAmount;
    @Column(length = 1000)
    private String notes;
    @Column(name = "void_reason", length = 500)
    private String voidReason;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Column(name = "created_by", nullable = false, length = 32)
    private String createdBy;
    @Column(name = "recorded_at")
    private Instant recordedAt;
    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("lineNumber ASC")
    private List<SupplierInvoiceLine> lines = new ArrayList<>();

    protected SupplierInvoice() {}

    public SupplierInvoice(PurchaseOrder order, String invoiceNumber, LocalDate invoiceDate,
            LocalDate dueDate, BigDecimal taxAmount, String taxTreatment, String notes, String createdBy) {
        this.purchaseOrder = order;
        this.supplier = order.getSupplier();
        this.invoiceNumber = clean(invoiceNumber);
        this.invoiceDate = invoiceDate;
        this.dueDate = dueDate;
        this.currency = order.getCurrency();
        this.status = "DRAFT";
        this.taxAmount = money(taxAmount);
        this.taxTreatment = clean(taxTreatment);
        this.notes = clean(notes);
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        recalculateTotals();
    }

    public void updateHeader(String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
            BigDecimal taxAmount, String taxTreatment, String notes) {
        requireDraft();
        this.invoiceNumber = clean(invoiceNumber);
        this.invoiceDate = invoiceDate;
        this.dueDate = dueDate;
        this.taxAmount = money(taxAmount);
        this.taxTreatment = clean(taxTreatment);
        this.notes = clean(notes);
        this.updatedAt = Instant.now();
        recalculateTotals();
    }

    public void replaceLines(List<SupplierInvoiceLine> replacement) {
        requireDraft();
        lines.clear();
        int number = 1;
        for (SupplierInvoiceLine line : replacement) {
            line.attach(this, number++);
            lines.add(line);
        }
        updatedAt = Instant.now();
        recalculateTotals();
    }

    public void record(boolean discrepancy, boolean pendingReceipt) {
        requireDraft();
        if (lines.isEmpty()) throw new IllegalStateException("A supplier invoice must contain at least one line");
        status = discrepancy ? "DISCREPANCY" : pendingReceipt ? "PENDING_RECEIPT" : "MATCHED";
        recordedAt = Instant.now();
        updatedAt = recordedAt;
    }

    public void voidDraft(String reason) {
        requireDraft();
        this.voidReason = clean(reason);
        if (voidReason == null) throw new IllegalArgumentException("A void reason is required");
        status = "VOID";
        updatedAt = Instant.now();
    }

    private void recalculateTotals() {
        subtotal = lines.stream().map(SupplierInvoiceLine::getLineTotal)
            .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
        totalAmount = subtotal.add(taxAmount == null ? BigDecimal.ZERO : taxAmount)
            .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private void requireDraft() {
        if (!"DRAFT".equals(status)) throw new IllegalStateException("Only draft supplier invoices can be edited");
    }
    private static BigDecimal money(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    public UUID getId() { return id; }
    public Supplier getSupplier() { return supplier; }
    public PurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public LocalDate getDueDate() { return dueDate; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public String getTaxTreatment() { return taxTreatment; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getNotes() { return notes; }
    public String getVoidReason() { return voidReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public List<SupplierInvoiceLine> getLines() { return List.copyOf(lines); }
}
