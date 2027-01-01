package com.aicafe.finance;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "expense_bills")
public class ExpenseBill {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "supplier_id") private Supplier supplier;
    @Column(name = "invoice_number", length = 100) private String invoiceNumber;
    @Column(nullable = false, length = 500) private String description;
    @Column(nullable = false, length = 60) private String category;
    @Column(name = "incurred_date", nullable = false) private LocalDate incurredDate;
    @Column(name = "due_date") private LocalDate dueDate;
    @Column(nullable = false, length = 3) private String currency;
    @Column(name = "net_amount", nullable = false, precision = 12, scale = 2) private BigDecimal netAmount;
    @Column(name = "tax_amount", nullable = false, precision = 12, scale = 2) private BigDecimal taxAmount;
    @Column(name = "gross_amount", nullable = false, precision = 12, scale = 2) private BigDecimal grossAmount;
    @Column(name = "tax_treatment", nullable = false, length = 24) private String taxTreatment;
    @Column(nullable = false) private boolean recurring;
    @Column(nullable = false, length = 20) private String status;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "created_by", nullable = false, length = 32) private String createdBy;
    @Version private Long version;
    @OneToMany(mappedBy = "expense", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("paidAt ASC") private List<ExpensePayment> payments = new ArrayList<>();

    protected ExpenseBill() {}
    public ExpenseBill(Supplier supplier, String invoiceNumber, String description, String category,
        LocalDate incurredDate, LocalDate dueDate, String currency, BigDecimal netAmount,
        BigDecimal taxAmount, BigDecimal grossAmount, String taxTreatment, boolean recurring, String createdBy) {
        this.supplier = supplier;
        this.invoiceNumber = clean(invoiceNumber);
        this.description = description.trim();
        this.category = category.trim().toUpperCase(java.util.Locale.ROOT);
        this.incurredDate = incurredDate;
        this.dueDate = dueDate;
        this.currency = currency;
        this.netAmount = netAmount;
        this.taxAmount = taxAmount;
        this.grossAmount = grossAmount;
        this.taxTreatment = taxTreatment;
        this.recurring = recurring;
        this.status = "OPEN";
        this.createdAt = Instant.now();
        this.createdBy = createdBy;
    }
    public void addPayment(ExpensePayment payment, BigDecimal totalPaid) {
        if (totalPaid.add(payment.getAmount()).compareTo(grossAmount) > 0)
            throw new IllegalArgumentException("Payment exceeds the outstanding bill balance");
        payments.add(payment);
        this.status = totalPaid.add(payment.getAmount()).compareTo(grossAmount) == 0 ? "PAID" : "PARTIALLY_PAID";
    }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public Supplier getSupplier() { return supplier; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public String getDescription() { return description; }
    public String getCategory() { return category; }
    public LocalDate getIncurredDate() { return incurredDate; }
    public LocalDate getDueDate() { return dueDate; }
    public String getCurrency() { return currency; }
    public BigDecimal getNetAmount() { return netAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getGrossAmount() { return grossAmount; }
    public String getTaxTreatment() { return taxTreatment; }
    public boolean isRecurring() { return recurring; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public List<ExpensePayment> getPayments() { return List.copyOf(payments); }
}
