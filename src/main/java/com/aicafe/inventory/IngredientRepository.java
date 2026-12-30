package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IngredientRepository extends JpaRepository<Ingredient, UUID> {
    List<Ingredient> findAllByOrderByNameAsc();
    List<Ingredient> findAllByOrderByIdAsc();
    boolean existsByNameIgnoreCase(String name);

    // A no-op row update serializes stock checks and writes for this ingredient on SQLite and PostgreSQL.
    @Modifying
    @Query(value = "UPDATE ingredients SET name = name WHERE id = :id", nativeQuery = true)
    int lockForStockMovement(@Param("id") UUID id);
}
