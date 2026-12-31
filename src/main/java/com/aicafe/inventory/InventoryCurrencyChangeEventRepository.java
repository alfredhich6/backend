package com.aicafe.inventory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryCurrencyChangeEventRepository extends JpaRepository<InventoryCurrencyChangeEvent, UUID> {
    Optional<InventoryCurrencyChangeEvent> findByRequestId(UUID requestId);
    List<InventoryCurrencyChangeEvent> findTop100ByOrderByRecordedAtDesc();
    List<InventoryCurrencyChangeEvent> findAllByOrderByEffectiveAtAsc();
}
