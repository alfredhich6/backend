package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inventory_stock_movements", uniqueConstraints = {
    @UniqueConstraint(name = "uq_inventory_movement_operation_type", columnNames = {"operation_id", "movement_type"})
})
public class InventoryStockMovement {
    @Id @GeneratedValue private UUID id;
    @Column(name = "operation_id", nullable = false) private UUID operationId;
    @Column(name = "request_fingerprint", nullable = false, length = 64) private String requestFingerprint;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false) private Ingredient ingredient;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false) private InventoryLocation location;
    @Column(name = "movement_type", nullable = false, length = 24) private String movementType;
    @Column(name = "quantity_base", nullable = false, precision = 18, scale = 9) private BigDecimal quantityBase;
    @Column(name = "counted_quantity_base", precision = 18, scale = 9) private BigDecimal countedQuantityBase;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_pack_id") private IngredientPurchasePack purchasePack;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_price_id") private IngredientPurchasePrice purchasePrice;
    @Column(length = 100) private String reference;
    @Column(length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected InventoryStockMovement() {}

    public InventoryStockMovement(UUID operationId, String requestFingerprint, Ingredient ingredient,
            InventoryLocation location, String movementType, BigDecimal quantityBase,
            BigDecimal countedQuantityBase, IngredientPurchasePack purchasePack,
            String reference, String reason, String recordedBy) {
        this(operationId, requestFingerprint, ingredient, location, movementType, quantityBase,
            countedQuantityBase, purchasePack, null, reference, reason, recordedBy);
    }

    public InventoryStockMovement(UUID operationId, String requestFingerprint, Ingredient ingredient,
            InventoryLocation location, String movementType, BigDecimal quantityBase,
            BigDecimal countedQuantityBase, IngredientPurchasePack purchasePack, IngredientPurchasePrice purchasePrice,
            String reference, String reason, String recordedBy) {
        this.operationId = operationId;
        this.requestFingerprint = requestFingerprint;
        this.ingredient = ingredient;
        this.location = location;
        this.movementType = movementType;
        this.quantityBase = quantityBase;
        this.countedQuantityBase = countedQuantityBase;
        this.purchasePack = purchasePack;
        this.purchasePrice = purchasePrice;
        this.reference = clean(reference);
        this.reason = clean(reason);
        this.recordedBy = recordedBy;
        this.recordedAt = Instant.now();
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
    public UUID getId() { return id; }
    public UUID getOperationId() { return operationId; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public Ingredient getIngredient() { return ingredient; }
    public InventoryLocation getLocation() { return location; }
    public String getMovementType() { return movementType; }
    public BigDecimal getQuantityBase() { return quantityBase; }
    public BigDecimal getCountedQuantityBase() { return countedQuantityBase; }
    public IngredientPurchasePack getPurchasePack() { return purchasePack; }
    public IngredientPurchasePrice getPurchasePrice() { return purchasePrice; }
    public String getReference() { return reference; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
