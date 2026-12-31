package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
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
    @Column(name = "actual_unit_price", precision = 18, scale = 6)
    private BigDecimal actualUnitPrice;
    @Column(name = "inventory_posting_status", nullable = false, length = 24)
    private String inventoryPostingStatus = "NOT_LINKED";
    @Column(name = "inventory_posting_note", length = 500)
    private String inventoryPostingNote;
    @Column(name = "inventory_movement_operation_id")
    private UUID inventoryMovementOperationId;
    @Column(name = "inventory_posted_quantity_base", precision = 18, scale = 9)
    private BigDecimal inventoryPostedQuantityBase;
    @Column(name = "inventory_base_currency", length = 3)
    private String inventoryBaseCurrency;
    @Column(name = "inventory_base_value", precision = 24, scale = 9)
    private BigDecimal inventoryBaseValue;
    @Column(name = "inventory_posted_at")
    private Instant inventoryPostedAt;

    protected PurchaseOrderReceiptLine() {}
    public PurchaseOrderReceiptLine(PurchaseOrderLine line, BigDecimal quantity, BigDecimal actualUnitPrice) {
        this.purchaseOrderLine = line;
        this.receivedQuantity = quantity;
        this.actualUnitPrice = actualUnitPrice;
        boolean linked = line.getInventoryPurchasePack() != null && line.getInventoryLocation() != null;
        this.inventoryPostingStatus = linked ? "PENDING" : "NOT_LINKED";
        this.inventoryPostingNote = linked ? "Waiting for Inventory stock posting." : "No Inventory purchase-pack and location mapping was selected for this order line.";
    }
    void attach(PurchaseOrderReceipt parent) { this.receipt = parent; }
    public void setActualUnitPrice(BigDecimal value) { this.actualUnitPrice = value; }
    public void markPosted(UUID operationId, BigDecimal quantityBase, String baseCurrency,
            BigDecimal baseValue, boolean valued, String note) {
        this.inventoryMovementOperationId = operationId;
        this.inventoryPostedQuantityBase = quantityBase;
        this.inventoryBaseCurrency = baseCurrency;
        this.inventoryBaseValue = baseValue;
        this.inventoryPostedAt = Instant.now();
        this.inventoryPostingStatus = valued ? "POSTED_VALUED" : "POSTED_UNVALUED";
        this.inventoryPostingNote = clean(note);
    }
    public void markFailed(String note) {
        this.inventoryPostingStatus = "FAILED";
        this.inventoryPostingNote = clean(note);
    }
    public void markPending() {
        this.inventoryPostingStatus = "PENDING";
        this.inventoryPostingNote = "Waiting for Inventory stock posting.";
    }
    private static String clean(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }
    public UUID getId() { return id; }
    public PurchaseOrderReceipt getReceipt() { return receipt; }
    public PurchaseOrderLine getPurchaseOrderLine() { return purchaseOrderLine; }
    public BigDecimal getReceivedQuantity() { return receivedQuantity; }
    public BigDecimal getActualUnitPrice() { return actualUnitPrice; }
    public String getInventoryPostingStatus() { return inventoryPostingStatus; }
    public String getInventoryPostingNote() { return inventoryPostingNote; }
    public UUID getInventoryMovementOperationId() { return inventoryMovementOperationId; }
    public BigDecimal getInventoryPostedQuantityBase() { return inventoryPostedQuantityBase; }
    public String getInventoryBaseCurrency() { return inventoryBaseCurrency; }
    public BigDecimal getInventoryBaseValue() { return inventoryBaseValue; }
    public Instant getInventoryPostedAt() { return inventoryPostedAt; }
}
