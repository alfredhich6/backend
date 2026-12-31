package com.aicafe.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CafeOrderRepository extends JpaRepository<CafeOrder, UUID> {
    Optional<CafeOrder> findByPublicId(UUID publicId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CafeOrder o where o.publicId = :publicId")
    Optional<CafeOrder> findByPublicIdForUpdate(@Param("publicId") UUID publicId);
    List<CafeOrder> findAllByOrderByCreatedAtAsc();
    List<CafeOrder> findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(String status, Instant start, Instant end);
    Page<CafeOrder> findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(String status, Instant start, Instant end, Pageable pageable);
    List<CafeOrder> findAllByStatusAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(String status, Instant start, Instant end);
    Page<CafeOrder> findAllByStatusAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(String status, Instant start, Instant end, Pageable pageable);
    List<CafeOrder> findTop6ByOrderByCreatedAtDesc();
    long countByStatus(String status);
    boolean existsByTableIdAndStatusIn(UUID tableId, List<String> statuses);
    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant start, Instant end);

    @Query("select coalesce(sum(o.total), 0) from CafeOrder o where o.status = 'COMPLETED' and o.createdAt >= :start and o.createdAt < :end")
    BigDecimal completedSalesBetween(@Param("start") Instant start, @Param("end") Instant end);
}
