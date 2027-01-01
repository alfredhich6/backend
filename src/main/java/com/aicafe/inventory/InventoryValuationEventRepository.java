package com.aicafe.inventory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryValuationEventRepository extends JpaRepository<InventoryValuationEvent, UUID> {
    Optional<InventoryValuationEvent> findByRequestId(UUID requestId);
    List<InventoryValuationEvent> findAllByReferenceAndEventTypeOrderByRecordedAtAsc(String reference, String eventType);
    List<InventoryValuationEvent> findTop200ByIngredient_IdAndLocation_IdOrderByRecordedAtDesc(UUID ingredientId, UUID locationId);
    List<InventoryValuationEvent> findAllByIngredient_IdAndLocation_IdAndRecordedAtGreaterThanEqualOrderByRecordedAtAsc(UUID ingredientId, UUID locationId, java.time.Instant recordedAt);
}
