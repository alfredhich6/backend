package com.aicafe.finance;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayableReconciliationSnapshotRepository extends JpaRepository<PayableReconciliationSnapshot, UUID> {
    List<PayableReconciliationSnapshot> findTop100ByOrderByCapturedAtDesc();
}
