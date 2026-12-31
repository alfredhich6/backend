package com.aicafe.orders;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderAdjustmentRepository extends JpaRepository<OrderAdjustment, UUID> {
    List<OrderAdjustment> findAllByOrder_IdOrderByRecordedAtAsc(UUID orderId);
    java.util.Optional<OrderAdjustment> findByRequestId(UUID requestId);
    boolean existsByReversalOfId(UUID reversalOfId);
}
