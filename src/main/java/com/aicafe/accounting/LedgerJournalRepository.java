package com.aicafe.accounting;

import java.time.LocalDate;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerJournalRepository extends JpaRepository<LedgerJournal, UUID> {
    Optional<LedgerJournal> findByRequestKey(String requestKey);
    Optional<LedgerJournal> findByReversalOf_Id(UUID originalJournalId);
    List<LedgerJournal> findTop200ByOrderByEntryDateDescCreatedAtDesc();
    Page<LedgerJournal> findAllByEntryDateLessThanEqual(LocalDate asOfDate, Pageable pageable);
    @Query("select j.reversalOf.id from LedgerJournal j where j.reversalOf.id in :originalIds")
    List<UUID> findReversedOriginalIds(@Param("originalIds") Collection<UUID> originalIds);
}
