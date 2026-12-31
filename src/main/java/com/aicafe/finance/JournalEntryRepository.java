package com.aicafe.finance;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface JournalEntryRepository extends JpaRepository<JournalEntry,UUID>{
 Optional<JournalEntry> findByRequestId(UUID requestId);
 List<JournalEntry> findTop200ByEffectiveDateBetweenOrderByEffectiveDateDescCreatedAtDesc(LocalDate from,LocalDate to);
}
