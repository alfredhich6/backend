package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Entity
@Table(name = "supplier_credit_note_lines", uniqueConstraints = @UniqueConstraint(
    name = "uq_supplier_credit_note_invoice_line", columnNames = {"credit_note_id", "supplier_invoice_line_id"}))
public class SupplierCreditNoteLine {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "credit_note_id", nullable = false)
    private SupplierCreditNote creditNote;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_invoice_line_id", nullable = false)
    private SupplierInvoiceLine supplierInvoiceLine;
    @Column(name = "line_number", nullable = false)
    private int lineNumber;
    @Column(nullable = false, length = 200)
    private String description;
    @Column(nullable = false, length = 30)
    private String unit;
    @Column(name = "credited_quantity", nullable = false, precision = 18, scale = 6)
    private BigDecimal creditedQuantity;
    @Column(name = "credit_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal creditAmount;

    protected SupplierCreditNoteLine() {}
    public SupplierCreditNoteLine(SupplierInvoiceLine invoiceLine, BigDecimal creditedQuantity, BigDecimal creditAmount) {
        this.supplierInvoiceLine = invoiceLine;
        this.description = invoiceLine.getDescription();
        this.unit = invoiceLine.getUnit();
        this.creditedQuantity = creditedQuantity;
        this.creditAmount = creditAmount.setScale(2, RoundingMode.HALF_UP);
    }
    void attach(SupplierCreditNote parent, int number) { this.creditNote = parent; this.lineNumber = number; }
    public UUID getId() { return id; }
    public SupplierCreditNote getCreditNote() { return creditNote; }
    public SupplierInvoiceLine getSupplierInvoiceLine() { return supplierInvoiceLine; }
    public int getLineNumber() { return lineNumber; }
    public String getDescription() { return description; }
    public String getUnit() { return unit; }
    public BigDecimal getCreditedQuantity() { return creditedQuantity; }
    public BigDecimal getCreditAmount() { return creditAmount; }
}
