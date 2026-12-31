package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupplierPaymentAllocationRepository extends JpaRepository<SupplierPaymentAllocation, UUID> {
    @Query("""
        select coalesce(sum(a.amount), 0)
        from SupplierPaymentAllocation a
        where a.supplierInvoice.id = :invoiceId
        """)
    BigDecimal totalPaid(@Param("invoiceId") UUID invoiceId);
}
