package com.aicafe.orders;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRefundRepository extends JpaRepository<OrderRefund, UUID> {
    List<OrderRefund> findByOrder_IdOrderByRecordedAtDesc(UUID orderId);
    java.util.Optional<OrderRefund> findByRequestKey(String requestKey);
    List<OrderRefund> findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanOrderByRecordedAtAsc(
        java.time.Instant start, java.time.Instant end);

    @Query("""
        select coalesce(sum(r.amount), 0)
        from OrderRefund r
        where r.order.id = :orderId
        """)
    BigDecimal totalRefunded(@Param("orderId") UUID orderId);
}
