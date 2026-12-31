package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "supplier_credit_notes", uniqueConstraints = @UniqueConstraint(
    name = "uq_supplier_credit_note_number", columnNames = {"supplier_id", "credit_note_number"}))
public class SupplierCreditNote {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_invoice_id", nullable = false)
    private SupplierInvoice supplierInvoice;
    @Column(name = "credit_note_number", nullable = false, length = 120)
    private String creditNoteNumber;
    @Column(name = "credit_date", nullable = false)
    private LocalDate creditDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, length = 24)
    private String status;
    @Column(name = "tax_credit_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxCreditAmount;
    @Column(name = "total_credit_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalCreditAmount;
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
    @OneToMany(mappedBy = "creditNote", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("lineNumber ASC")
    private List<SupplierCreditNoteLine> lines = new ArrayList<>();

    protected SupplierCreditNote() {}

    public SupplierCreditNote(SupplierInvoice invoice, String number, LocalDate date,
            BigDecimal taxCreditAmount, String notes, String createdBy) {
        this.supplierInvoice = invoice;
        this.supplier = invoice.getSupplier();
        this.creditNoteNumber = clean(number);
        this.creditDate = date;
        this.currency = invoice.getCurrency();
        this.status = "DRAFT";
        this.taxCreditAmount = money(taxCreditAmount);
        this.notes = clean(notes);
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        recalculateTotal();
    }

    public void updateHeader(String number, LocalDate date, BigDecimal taxCreditAmount, String notes) {
        requireDraft();
        this.creditNoteNumber = clean(number);
        this.creditDate = date;
        this.taxCreditAmount = money(taxCreditAmount);
        this.notes = clean(notes);
        this.updatedAt = Instant.now();
        recalculateTotal();
    }

    public void replaceLines(List<SupplierCreditNoteLine> replacement) {
        requireDraft();
        lines.clear();
        int number = 1;
        for (SupplierCreditNoteLine line : replacement) {
            line.attach(this, number++);
            lines.add(line);
        }
        updatedAt = Instant.now();
        recalculateTotal();
    }

    public void record() {
        requireDraft();
        if (lines.isEmpty()) throw new IllegalStateException("A supplier credit note must contain at least one line");
        if (totalCreditAmount.signum() <= 0) throw new IllegalStateException("A supplier credit note must have a positive credit amount");
        status = "RECORDED";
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

    private void recalculateTotal() {
        BigDecimal lineTotal = lines.stream().map(SupplierCreditNoteLine::getCreditAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        totalCreditAmount = lineTotal.add(taxCreditAmount == null ? BigDecimal.ZERO : taxCreditAmount)
            .setScale(2, RoundingMode.HALF_UP);
    }

    private void requireDraft() {
        if (!"DRAFT".equals(status)) throw new IllegalStateException("Only draft supplier credit notes can be edited");
    }
    private static BigDecimal money(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value.setScale(2, RoundingMode.HALF_UP);
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    public UUID getId() { return id; }
    public Supplier getSupplier() { return supplier; }
    public SupplierInvoice getSupplierInvoice() { return supplierInvoice; }
    public String getCreditNoteNumber() { return creditNoteNumber; }
    public LocalDate getCreditDate() { return creditDate; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public BigDecimal getTaxCreditAmount() { return taxCreditAmount; }
    public BigDecimal getTotalCreditAmount() { return totalCreditAmount; }
    public String getNotes() { return notes; }
    public String getVoidReason() { return voidReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public List<SupplierCreditNoteLine> getLines() { return List.copyOf(lines); }
}
