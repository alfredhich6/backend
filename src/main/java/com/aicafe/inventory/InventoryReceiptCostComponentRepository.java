package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryReceiptCostComponentRepository
        extends JpaRepository<InventoryReceiptCostComponent, UUID> {
    List<InventoryReceiptCostComponent> findAllByReceiptOperationIdOrderByRecordedAtAsc(UUID receiptOperationId);
}
