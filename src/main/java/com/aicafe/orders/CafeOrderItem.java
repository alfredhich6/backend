package com.aicafe.orders;

import com.aicafe.inventory.InventoryRecipe;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "cafe_order_items")
public class CafeOrderItem {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false) private CafeOrder order;
    @Column(name = "menu_item_id", nullable = false) private UUID menuItemId;
    @Column(name = "item_name", nullable = false, length = 120) private String itemName;
    @Column(name = "category_id") private UUID categoryId;
    @Column(name = "category_name", length = 80) private String categoryName;
    @Column(nullable = false) private int quantity;
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2) private BigDecimal unitPrice;
    @Column(name = "discount_total", nullable = false, precision = 10, scale = 2) private BigDecimal discountTotal = BigDecimal.ZERO;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_id") private InventoryRecipe recipe;

    protected CafeOrderItem() {}

    public CafeOrderItem(UUID menuItemId, String name, int quantity, BigDecimal price) {
        this(menuItemId, name, null, null, quantity, price, null);
    }

    public CafeOrderItem(UUID menuItemId, String name, UUID categoryId, String categoryName,
            int quantity, BigDecimal price) {
        this(menuItemId, name, categoryId, categoryName, quantity, price, null);
    }

    public CafeOrderItem(UUID menuItemId, String name, UUID categoryId, String categoryName,
            int quantity, BigDecimal price, InventoryRecipe recipe) {
        this.menuItemId = menuItemId;
        this.itemName = name;
        this.categoryId = categoryId;
        this.categoryName = categoryName;
        this.quantity = quantity;
        this.unitPrice = price;
        this.recipe = recipe;
    }

    void setOrder(CafeOrder order) { this.order = order; }
    public void applyDiscount(BigDecimal amount) {
        BigDecimal remaining = getGrossAmount().subtract(discountTotal);
        if (amount == null || amount.signum() <= 0 || amount.compareTo(remaining) > 0)
            throw new IllegalArgumentException("Discount must be positive and cannot exceed the remaining item amount");
        discountTotal = discountTotal.add(amount).setScale(2, java.math.RoundingMode.HALF_UP);
    }
    public void reverseDiscount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.compareTo(discountTotal) > 0) throw new IllegalArgumentException("Discount reversal exceeds the remaining item discount");
        discountTotal = discountTotal.subtract(amount).setScale(2, java.math.RoundingMode.HALF_UP);
    }
    public BigDecimal getGrossAmount() { return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, java.math.RoundingMode.HALF_UP); }
    public BigDecimal getDiscountTotal() { return discountTotal; }
    public UUID getId() { return id; }
    public UUID getMenuItemId() { return menuItemId; }
    public String getItemName() { return itemName; }
    public UUID getCategoryId() { return categoryId; }
    public String getCategoryName() { return categoryName; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public InventoryRecipe getRecipe() { return recipe; }
}
