package com.aicafe.inventory;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryValuationBalanceRepository extends JpaRepository<InventoryValuationBalance, UUID> {
    Optional<InventoryValuationBalance> findByIngredient_IdAndLocation_Id(UUID ingredientId, UUID locationId);
}
