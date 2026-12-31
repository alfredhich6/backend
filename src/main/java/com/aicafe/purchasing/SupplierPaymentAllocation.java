package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "supplier_payment_allocations", uniqueConstraints = @UniqueConstraint(
    name = "uq_supplier_payment_invoice", columnNames = {"payment_id", "supplier_invoice_id"}))
public class SupplierPaymentAllocation {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", nullable = false)
    private SupplierPayment payment;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_invoice_id", nullable = false)
    private SupplierInvoice supplierInvoice;
    @Column(name = "line_number", nullable = false)
    private int lineNumber;
    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    protected SupplierPaymentAllocation() {}
    public SupplierPaymentAllocation(SupplierInvoice invoice, BigDecimal amount) {
        this.supplierInvoice = invoice;
        this.amount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
    }
    void attach(SupplierPayment payment, int lineNumber) {
        this.payment = payment;
        this.lineNumber = lineNumber;
    }
    public UUID getId() { return id; }
    public SupplierPayment getPayment() { return payment; }
    public SupplierInvoice getSupplierInvoice() { return supplierInvoice; }
    public int getLineNumber() { return lineNumber; }
    public BigDecimal getAmount() { return amount; }
}
