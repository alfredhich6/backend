package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "purchase_order_receipt_lines")
public class PurchaseOrderReceiptLine {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "receipt_id", nullable = false)
    private PurchaseOrderReceipt receipt;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_line_id", nullable = false)
    private PurchaseOrderLine purchaseOrderLine;
    @Column(name = "received_quantity", nullable = false, precision = 18, scale = 6)
    private BigDecimal receivedQuantity;
    protected PurchaseOrderReceiptLine() {}
    public PurchaseOrderReceiptLine(PurchaseOrderLine line, BigDecimal quantity) {
        this.purchaseOrderLine = line; this.receivedQuantity = quantity;
    }
    void attach(PurchaseOrderReceipt parent) { this.receipt = parent; }
    public UUID getId() { return id; }
    public PurchaseOrderReceipt getReceipt() { return receipt; }
    public PurchaseOrderLine getPurchaseOrderLine() { return purchaseOrderLine; }
    public BigDecimal getReceivedQuantity() { return receivedQuantity; }
}
