package com.aicafe.inventory;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "inventory_costing_settings")
public class InventoryCostingSettings {
    @Id private Integer id;
    @Column(name = "costing_method", nullable = false, length = 32) private String costingMethod;
    @Column(name = "base_currency", nullable = false, length = 3) private String baseCurrency;
    @Column(name = "effective_at", nullable = false) private Instant effectiveAt;
    protected InventoryCostingSettings() {}
    public Integer getId() { return id; }
    public String getCostingMethod() { return costingMethod; }
    public String getBaseCurrency() { return baseCurrency; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public void changeBaseCurrency(String currency, Instant effectiveAt) {
        this.baseCurrency = currency;
        this.effectiveAt = effectiveAt;
    }
}
