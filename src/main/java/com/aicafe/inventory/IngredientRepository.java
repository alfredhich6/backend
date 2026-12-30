package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngredientRepository extends JpaRepository<Ingredient, UUID> {
    List<Ingredient> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);
}
