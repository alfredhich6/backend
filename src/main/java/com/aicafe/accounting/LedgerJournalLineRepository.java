package com.aicafe.accounting;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerJournalLineRepository extends JpaRepository<LedgerJournalLine, UUID> {
    boolean existsByAccount_Id(UUID accountId);
}
