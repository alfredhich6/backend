package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupplierCreditNoteLineRepository extends JpaRepository<SupplierCreditNoteLine, UUID> {
    @Query("""
        select coalesce(sum(l.creditedQuantity), 0)
        from SupplierCreditNoteLine l
        where l.supplierInvoiceLine.id = :invoiceLineId
          and l.creditNote.status = 'RECORDED'
          and l.creditNote.id <> :creditNoteId
        """)
    BigDecimal previouslyCreditedQuantity(@Param("invoiceLineId") UUID invoiceLineId, @Param("creditNoteId") UUID creditNoteId);

    @Query("""
        select coalesce(sum(l.creditAmount), 0)
        from SupplierCreditNoteLine l
        where l.supplierInvoiceLine.id = :invoiceLineId
          and l.creditNote.status = 'RECORDED'
          and l.creditNote.id <> :creditNoteId
        """)
    BigDecimal previouslyCreditedAmount(@Param("invoiceLineId") UUID invoiceLineId, @Param("creditNoteId") UUID creditNoteId);

    @Query("""
        select coalesce(sum(l.creditedQuantity), 0)
        from SupplierCreditNoteLine l
        where l.supplierInvoiceLine.id = :invoiceLineId
          and l.creditNote.status = 'RECORDED'
        """)
    BigDecimal recordedCreditedQuantity(@Param("invoiceLineId") UUID invoiceLineId);

    @Query("""
        select coalesce(sum(l.creditAmount), 0)
        from SupplierCreditNoteLine l
        where l.supplierInvoiceLine.id = :invoiceLineId
          and l.creditNote.status = 'RECORDED'
        """)
    BigDecimal recordedCreditedAmount(@Param("invoiceLineId") UUID invoiceLineId);
}
