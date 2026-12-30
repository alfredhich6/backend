package com.aicafe.inventory;

import com.aicafe.menu.MenuItem;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "inventory_recipes", uniqueConstraints = {
    @UniqueConstraint(name = "uq_inventory_recipe_menu_version", columnNames = {"menu_item_id", "version"})
})
public class InventoryRecipe {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "menu_item_id", nullable = false) private MenuItem menuItem;
    @Column(nullable = false) private int version;
    @Column(name = "yield_quantity", nullable = false, precision = 18, scale = 9) private BigDecimal yieldQuantity;
    @Column(name = "yield_unit", nullable = false, length = 12) private String yieldUnit = "EACH";
    @Column(length = 1000) private String notes;
    @Column(name = "created_by", nullable = false, length = 100) private String createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineOrder ASC") private List<InventoryRecipeLine> lines = new ArrayList<>();

    protected InventoryRecipe() {}
    public InventoryRecipe(MenuItem menuItem, int version, BigDecimal yieldQuantity, String notes, String createdBy) {
        this.menuItem = menuItem;
        this.version = version;
        this.yieldQuantity = yieldQuantity;
        this.notes = clean(notes);
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }
    public void addLine(InventoryRecipeLine line) {
        lines.add(line);
        line.setRecipe(this);
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public MenuItem getMenuItem() { return menuItem; }
    public int getVersion() { return version; }
    public BigDecimal getYieldQuantity() { return yieldQuantity; }
    public String getYieldUnit() { return yieldUnit; }
    public String getNotes() { return notes; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public List<InventoryRecipeLine> getLines() { return lines; }
}
