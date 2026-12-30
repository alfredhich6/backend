package com.aicafe.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface InventoryCostingSettingsRepository extends JpaRepository<InventoryCostingSettings, Integer> {
    // A no-op update serializes all stock writes against an atomic base-currency change.
    @Modifying
    @Query(value = "UPDATE inventory_costing_settings SET base_currency = base_currency WHERE id = 1", nativeQuery = true)
    int lockCurrent();
}
