package com.aicafe.finance;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface JournalEntryRepository extends JpaRepository<JournalEntry,UUID>{
 Optional<JournalEntry> findByRequestId(UUID requestId);
 List<JournalEntry> findTop200ByEffectiveDateBetweenOrderByEffectiveDateDescCreatedAtDesc(LocalDate from,LocalDate to);
 List<JournalEntry> findAllByStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateAsc(String status,LocalDate asOfDate);
 @Query("select (count(j)>0) from JournalEntry j join j.lines l where j.status=:status and l.account.id=:accountId")
 boolean existsByStatusAndLinesAccountId(@Param("status") String status,@Param("accountId") UUID accountId);
}
