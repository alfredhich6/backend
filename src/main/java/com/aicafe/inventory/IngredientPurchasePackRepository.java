package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngredientPurchasePackRepository extends JpaRepository<IngredientPurchasePack, UUID> {
    List<IngredientPurchasePack> findAllByOrderByCreatedAtDesc();
}
