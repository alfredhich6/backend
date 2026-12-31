package com.aicafe.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerOpeningBalanceBatchRepository extends JpaRepository<LedgerOpeningBalanceBatch,UUID> {
    Optional<LedgerOpeningBalanceBatch> findByRequestId(UUID requestId);
    boolean existsByCurrency(String currency);
    List<LedgerOpeningBalanceBatch> findAllByOrderByEffectiveDateDescCreatedAtDesc();
}
