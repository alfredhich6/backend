package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngredientPurchasePriceRepository extends JpaRepository<IngredientPurchasePrice, UUID> {
    List<IngredientPurchasePrice> findAllByPurchasePackIdOrderByEffectiveDateDescRecordedAtDesc(UUID purchasePackId);
    List<IngredientPurchasePrice> findAllByOrderByEffectiveDateDescRecordedAtDesc();
}
