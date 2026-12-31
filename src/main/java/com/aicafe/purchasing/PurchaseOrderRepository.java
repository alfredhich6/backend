package com.aicafe.purchasing;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder,UUID>{List<PurchaseOrder> findTop200ByOrderByCreatedAtDesc();}
