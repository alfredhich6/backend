package com.aicafe.purchasing;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, UUID> {
    List<SupplierPayment> findTop200ByOrderByRecordedAtDesc();
    java.util.Optional<SupplierPayment> findByRequestKey(String requestKey);
}
