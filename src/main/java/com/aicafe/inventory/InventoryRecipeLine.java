package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "inventory_recipe_lines", uniqueConstraints = {
    @UniqueConstraint(name = "uq_inventory_recipe_line_ingredient", columnNames = {"recipe_id", "ingredient_id"})
})
public class InventoryRecipeLine {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false) private InventoryRecipe recipe;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "ingredient_id", nullable = false) private Ingredient ingredient;
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "stock_location_id") private InventoryLocation stockLocation;
    @Column(name = "quantity_base", nullable = false, precision = 18, scale = 9) private BigDecimal quantityBase;
    @Column(name = "line_order", nullable = false) private int lineOrder;

    protected InventoryRecipeLine() {}
    public InventoryRecipeLine(Ingredient ingredient, InventoryLocation stockLocation, BigDecimal quantityBase, int lineOrder) {
        this.ingredient = ingredient;
        this.stockLocation = stockLocation;
        this.quantityBase = quantityBase;
        this.lineOrder = lineOrder;
    }
    void setRecipe(InventoryRecipe recipe) { this.recipe = recipe; }
    public UUID getId() { return id; }
    public Ingredient getIngredient() { return ingredient; }
    public InventoryLocation getStockLocation() { return stockLocation; }
    public BigDecimal getQuantityBase() { return quantityBase; }
    public int getLineOrder() { return lineOrder; }
}
