package com.aicafe.inventory;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryStockMovementRepository extends JpaRepository<InventoryStockMovement, UUID> {
    List<InventoryStockMovement> findAllByOperationIdOrderByRecordedAtAsc(UUID operationId);
    boolean existsByIngredient_IdAndLocation_IdAndRecordedAtGreaterThanAndOperationIdNot(
        UUID ingredientId, UUID locationId, java.time.Instant recordedAt, UUID operationId);
    List<InventoryStockMovement> findAllByOrderByRecordedAtDesc(Pageable pageable);
    Page<InventoryStockMovement> findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanAndMovementTypeIn(
        java.time.Instant start, java.time.Instant end, List<String> movementTypes, Pageable pageable);

    @Query("""
        select coalesce(sum(m.quantityBase), 0)
        from InventoryStockMovement m
        where m.ingredient.id = :ingredientId and m.location.id = :locationId
        """)
    BigDecimal balance(@Param("ingredientId") UUID ingredientId, @Param("locationId") UUID locationId);

    @Query("""
        select m.ingredient.id, m.ingredient.name, m.ingredient.baseUnit,
               m.location.id, m.location.name, sum(m.quantityBase)
        from InventoryStockMovement m
        group by m.ingredient.id, m.ingredient.name, m.ingredient.baseUnit,
                 m.location.id, m.location.name
        order by m.ingredient.name, m.location.name
        """)
    List<Object[]> balances();

    @Query("""
        select m from InventoryStockMovement m
        where (:ingredientId is null or m.ingredient.id = :ingredientId)
          and (:locationId is null or m.location.id = :locationId)
        order by m.recordedAt desc
        """)
    List<InventoryStockMovement> recent(@Param("ingredientId") UUID ingredientId,
        @Param("locationId") UUID locationId, Pageable pageable);
}
