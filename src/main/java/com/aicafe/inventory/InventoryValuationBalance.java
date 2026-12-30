package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inventory_valuation_balances", uniqueConstraints =
    @UniqueConstraint(name = "uq_inventory_valuation_pair", columnNames = {"ingredient_id", "location_id"}))
public class InventoryValuationBalance {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false) private Ingredient ingredient;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false) private InventoryLocation location;
    @Column(name = "quantity_base", nullable = false, precision = 18, scale = 9) private BigDecimal quantityBase;
    @Column(name = "inventory_value", nullable = false, precision = 24, scale = 9) private BigDecimal inventoryValue;
    @Column(nullable = false, length = 3) private String currency;
    @Column(nullable = false, length = 16) private String status;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected InventoryValuationBalance() {}
    public InventoryValuationBalance(Ingredient ingredient, InventoryLocation location, BigDecimal quantity,
            BigDecimal value, String currency) {
        this.ingredient = ingredient; this.location = location; this.quantityBase = quantity;
        this.inventoryValue = value; this.currency = currency; this.status = "VALUED"; this.updatedAt = Instant.now();
    }
    public UUID getId() { return id; }
    public Ingredient getIngredient() { return ingredient; }
    public InventoryLocation getLocation() { return location; }
    public BigDecimal getQuantityBase() { return quantityBase; }
    public BigDecimal getInventoryValue() { return inventoryValue; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void applyReceipt(BigDecimal receivedQuantity, BigDecimal receiptValue) {
        this.quantityBase = this.quantityBase.add(receivedQuantity).setScale(9, java.math.RoundingMode.HALF_UP);
        this.inventoryValue = this.inventoryValue.add(receiptValue).setScale(9, java.math.RoundingMode.HALF_UP);
        this.updatedAt = Instant.now();
        this.status = "VALUED";
    }
    public void applyAdjustment(BigDecimal quantityDelta, BigDecimal valueDelta,
            BigDecimal resultingQuantity, BigDecimal resultingValue) {
        this.quantityBase = resultingQuantity.setScale(9, java.math.RoundingMode.HALF_UP);
        this.inventoryValue = resultingValue.setScale(9, java.math.RoundingMode.HALF_UP);
        this.updatedAt = Instant.now();
        this.status = "VALUED";
    }
    public void revalue(BigDecimal value, String newCurrency) {
        this.inventoryValue = value.setScale(9, java.math.RoundingMode.HALF_UP);
        this.currency = newCurrency;
        this.updatedAt = Instant.now();
        this.status = "VALUED";
    }
    public BigDecimal averageUnitCost() {
        return quantityBase.signum() == 0 ? null : inventoryValue.divide(quantityBase, 9, java.math.RoundingMode.HALF_UP);
    }
}
