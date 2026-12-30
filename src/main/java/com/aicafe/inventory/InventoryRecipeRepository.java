package com.aicafe.inventory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryRecipeRepository extends JpaRepository<InventoryRecipe, UUID> {
    List<InventoryRecipe> findAllByOrderByCreatedAtDesc();
    List<InventoryRecipe> findByMenuItem_IdOrderByVersionDesc(UUID menuItemId);
    Optional<InventoryRecipe> findTopByMenuItem_IdOrderByVersionDesc(UUID menuItemId);
}
