package com.aicafe.finance;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "expense_payments")
public class ExpensePayment {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "expense_id", nullable = false) private ExpenseBill expense;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal amount;
    @Column(name = "paid_at", nullable = false) private Instant paidAt;
    @Column(nullable = false, length = 24) private String method;
    @Column(length = 120) private String reference;
    @Column(length = 500) private String note;
    @Column(name = "recorded_by", nullable = false, length = 32) private String recordedBy;

    protected ExpensePayment() {}
    public ExpensePayment(ExpenseBill expense, BigDecimal amount, String method, String reference, String note, String recordedBy) {
        this.expense = expense; this.amount = amount; this.method = method;
        this.reference = clean(reference); this.note = clean(note); this.recordedBy = recordedBy; this.paidAt = Instant.now();
    }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public UUID getExpenseId() { return expense.getId(); }
    public String getExpenseCurrency() { return expense.getCurrency(); }
    public String getExpenseCategory() { return expense.getCategory(); }
    public BigDecimal getAmount() { return amount; }
    public Instant getPaidAt() { return paidAt; }
    public String getMethod() { return method; }
    public String getReference() { return reference; }
    public String getNote() { return note; }
    public String getRecordedBy() { return recordedBy; }
}
