package com.aicafe.purchasing;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupplierCreditNoteRepository extends JpaRepository<SupplierCreditNote, UUID> {
    List<SupplierCreditNote> findTop200ByOrderByCreatedAtDesc();
    List<SupplierCreditNote> findAllBySupplierInvoice_IdOrderByCreditDateDesc(UUID invoiceId);
    Optional<SupplierCreditNote> findBySupplier_IdAndCreditNoteNumberIgnoreCase(UUID supplierId, String number);

    @Query("""
        select coalesce(sum(c.taxCreditAmount), 0)
        from SupplierCreditNote c
        where c.supplierInvoice.id = :invoiceId
          and c.status = 'RECORDED'
          and c.id <> :creditNoteId
        """)
    BigDecimal previouslyCreditedTax(@Param("invoiceId") UUID invoiceId, @Param("creditNoteId") UUID creditNoteId);

    @Query("""
        select coalesce(sum(c.totalCreditAmount), 0)
        from SupplierCreditNote c
        where c.supplierInvoice.id = :invoiceId
          and c.status = 'RECORDED'
        """)
    BigDecimal recordedCreditsForInvoice(@Param("invoiceId") UUID invoiceId);

    @Query("""
        select coalesce(sum(c.taxCreditAmount), 0)
        from SupplierCreditNote c
        where c.supplierInvoice.id = :invoiceId
          and c.status = 'RECORDED'
        """)
    BigDecimal recordedTaxCreditsForInvoice(@Param("invoiceId") UUID invoiceId);
}
