package com.aicafe.purchasing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierInvoiceRepository extends JpaRepository<SupplierInvoice, UUID> {
    List<SupplierInvoice> findTop200ByOrderByCreatedAtDesc();
    List<SupplierInvoice> findAllBySupplier_IdOrderByInvoiceDateDesc(UUID supplierId);
    List<SupplierInvoice> findAllByPurchaseOrder_IdOrderByInvoiceDateDesc(UUID purchaseOrderId);
    List<SupplierInvoice> findAllByStatusNotInOrderByDueDateAscInvoiceDateAsc(java.util.Collection<String> statuses);
    boolean existsBySupplier_IdAndInvoiceNumberIgnoreCase(UUID supplierId, String invoiceNumber);
    Optional<SupplierInvoice> findBySupplier_IdAndInvoiceNumberIgnoreCase(UUID supplierId, String invoiceNumber);
}
