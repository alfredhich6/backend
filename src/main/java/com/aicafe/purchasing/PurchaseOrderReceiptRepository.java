package com.aicafe.purchasing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PurchaseOrderReceiptRepository extends JpaRepository<PurchaseOrderReceipt, UUID> {
    Optional<PurchaseOrderReceipt> findByRequestKey(String requestKey);
    List<PurchaseOrderReceipt> findByPurchaseOrderIdOrderByReceivedAtDesc(UUID purchaseOrderId);
}
