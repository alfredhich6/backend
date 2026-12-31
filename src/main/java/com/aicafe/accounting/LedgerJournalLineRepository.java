package com.aicafe.accounting;

import java.util.UUID;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerJournalLineRepository extends JpaRepository<LedgerJournalLine, UUID> {
    boolean existsByAccount_Id(UUID accountId);
    @EntityGraph(attributePaths = {"journal", "account"})
    Page<LedgerJournalLine> findAllByJournal_EntryDateLessThanEqual(LocalDate asOfDate, Pageable pageable);
}
