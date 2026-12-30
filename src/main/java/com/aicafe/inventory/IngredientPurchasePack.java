package com.aicafe.inventory;

import com.aicafe.finance.Supplier;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ingredient_purchase_packs")
public class IngredientPurchasePack {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false) private Ingredient ingredient;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id", nullable = false) private Supplier supplier;
    @Column(name = "pack_label", nullable = false, length = 120) private String packLabel;
    @Column(name = "pack_quantity", nullable = false, precision = 18, scale = 9) private BigDecimal packQuantity;
    @Column(name = "pack_unit", nullable = false, length = 12) private String packUnit;
    @Column(name = "base_quantity", nullable = false, precision = 18, scale = 6) private BigDecimal baseQuantity;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected IngredientPurchasePack() {}
    public IngredientPurchasePack(Ingredient ingredient, Supplier supplier, String packLabel,
                                  BigDecimal packQuantity, String packUnit, BigDecimal baseQuantity) {
        this.ingredient = ingredient; this.supplier = supplier; this.packLabel = packLabel.trim();
        this.packQuantity = packQuantity; this.packUnit = packUnit; this.baseQuantity = baseQuantity;
        this.createdAt = Instant.now();
    }
    public UUID getId() { return id; }
    public Ingredient getIngredient() { return ingredient; }
    public Supplier getSupplier() { return supplier; }
    public String getPackLabel() { return packLabel; }
    public BigDecimal getPackQuantity() { return packQuantity; }
    public String getPackUnit() { return packUnit; }
    public BigDecimal getBaseQuantity() { return baseQuantity; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setActive(boolean active) { this.active = active; }
}
