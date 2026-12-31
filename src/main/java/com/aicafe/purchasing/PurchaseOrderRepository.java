package com.aicafe.purchasing;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder,UUID> {
 List<PurchaseOrder> findTop200ByOrderByCreatedAtDesc();
 List<PurchaseOrder> findTop500ByOrderByOrderDateDescCreatedAtDesc();
 List<PurchaseOrder> findAllBySupplier_IdOrderByOrderDateDesc(UUID supplierId);
 // An atomic write obtains the database row/write lock on both SQLite and PostgreSQL.
 @Modifying(flushAutomatically = true)
 @Query(value = "UPDATE purchase_orders SET updated_at = CURRENT_TIMESTAMP WHERE id = :id", nativeQuery = true)
 int acquireReceivingWriteLock(@Param("id") UUID id);
}
