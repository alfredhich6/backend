package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Entity
@Table(name = "supplier_invoice_lines", uniqueConstraints = @UniqueConstraint(
    name = "uq_supplier_invoice_order_line", columnNames = {"invoice_id", "purchase_order_line_id"}))
public class SupplierInvoiceLine {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", nullable = false)
    private SupplierInvoice invoice;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_line_id", nullable = false)
    private PurchaseOrderLine purchaseOrderLine;
    @Column(name = "line_number", nullable = false)
    private int lineNumber;
    @Column(nullable = false, length = 200)
    private String description;
    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal quantity;
    @Column(nullable = false, length = 30)
    private String unit;
    @Column(name = "unit_price", nullable = false, precision = 14, scale = 2)
    private BigDecimal unitPrice;
    @Column(name = "line_total", nullable = false, precision = 18, scale = 2)
    private BigDecimal lineTotal;
    @Column(name = "received_quantity_at_record", precision = 18, scale = 6)
    private BigDecimal receivedQuantityAtRecord;
    @Column(name = "previously_invoiced_quantity", precision = 18, scale = 6)
    private BigDecimal previouslyInvoicedQuantity;
    @Column(name = "cumulative_invoiced_quantity", precision = 18, scale = 6)
    private BigDecimal cumulativeInvoicedQuantity;
    @Column(name = "match_status", nullable = false, length = 24)
    private String matchStatus = "NOT_RECORDED";
    @Column(name = "match_note", length = 500)
    private String matchNote;

    protected SupplierInvoiceLine() {}
    public SupplierInvoiceLine(PurchaseOrderLine orderLine, BigDecimal quantity, BigDecimal unitPrice) {
        this.purchaseOrderLine = orderLine;
        this.description = orderLine.getDescription();
        this.unit = orderLine.getUnit();
        this.quantity = quantity;
        this.unitPrice = unitPrice.setScale(2, RoundingMode.HALF_UP);
        this.lineTotal = quantity.multiply(this.unitPrice).setScale(2, RoundingMode.HALF_UP);
    }
    void attach(SupplierInvoice parent, int number) { this.invoice = parent; this.lineNumber = number; }
    public void evaluate(BigDecimal received, BigDecimal previouslyInvoiced, BigDecimal ordered,
            BigDecimal orderedUnitPrice) {
        this.receivedQuantityAtRecord = received;
        this.previouslyInvoicedQuantity = previouslyInvoiced;
        this.cumulativeInvoicedQuantity = previouslyInvoiced.add(quantity);
        if (unitPrice.compareTo(orderedUnitPrice) != 0) {
            this.matchStatus = "DISCREPANCY";
            this.matchNote = "Invoice unit price " + unitPrice + " " + invoice.getCurrency()
                + " differs from the purchase-order unit price " + orderedUnitPrice + " " + invoice.getCurrency() + ".";
        } else if (cumulativeInvoicedQuantity.compareTo(ordered) > 0) {
            this.matchStatus = "DISCREPANCY";
            this.matchNote = "Cumulative invoiced quantity " + cumulativeInvoicedQuantity + " " + unit
                + " exceeds the ordered quantity " + ordered + " " + unit + ".";
        } else if (cumulativeInvoicedQuantity.compareTo(received) > 0) {
            this.matchStatus = "PENDING_RECEIPT";
            this.matchNote = "Cumulative invoiced quantity " + cumulativeInvoicedQuantity + " " + unit
                + " is higher than the quantity received so far (" + received + " " + unit + ").";
        } else {
            this.matchStatus = "MATCHED";
            this.matchNote = "Invoice quantity and unit price match the received purchase-order quantity.";
        }
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public SupplierInvoice getInvoice() { return invoice; }
    public PurchaseOrderLine getPurchaseOrderLine() { return purchaseOrderLine; }
    public int getLineNumber() { return lineNumber; }
    public String getDescription() { return description; }
    public BigDecimal getQuantity() { return quantity; }
    public String getUnit() { return unit; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public BigDecimal getReceivedQuantityAtRecord() { return receivedQuantityAtRecord; }
    public BigDecimal getPreviouslyInvoicedQuantity() { return previouslyInvoicedQuantity; }
    public BigDecimal getCumulativeInvoicedQuantity() { return cumulativeInvoicedQuantity; }
    public String getMatchStatus() { return matchStatus; }
    public String getMatchNote() { return matchNote; }
}
