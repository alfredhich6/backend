package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseOrderReceiptLineRepository extends JpaRepository<PurchaseOrderReceiptLine, UUID> {
    java.util.List<PurchaseOrderReceiptLine> findAllByPurchaseOrderLine_IdOrderByReceipt_ReceivedAtAsc(UUID lineId);
    @Query("select coalesce(sum(l.receivedQuantity), 0) from PurchaseOrderReceiptLine l where l.purchaseOrderLine.id = :lineId")
    BigDecimal receivedForOrderLine(@Param("lineId") UUID lineId);
}
