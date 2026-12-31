package com.aicafe.purchasing;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder,UUID> {
 List<PurchaseOrder> findTop200ByOrderByCreatedAtDesc();
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select o from PurchaseOrder o where o.id = :id")
 Optional<PurchaseOrder> findByIdForUpdate(@Param("id") UUID id);
}
