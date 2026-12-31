package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupplierInvoiceLineRepository extends JpaRepository<SupplierInvoiceLine, UUID> {
    @Query("""
        select coalesce(sum(l.quantity), 0)
        from SupplierInvoiceLine l
        where l.purchaseOrderLine.id = :lineId
          and l.invoice.id <> :invoiceId
          and l.invoice.status not in ('DRAFT', 'VOID')
        """)
    BigDecimal previouslyInvoicedForOrderLine(@Param("lineId") UUID lineId, @Param("invoiceId") UUID invoiceId);
}
