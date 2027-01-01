package com.aicafe.finance;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerSourcePostingRepository extends JpaRepository<LedgerSourcePosting,UUID> {
    Optional<LedgerSourcePosting> findBySourceTypeAndSourceReferenceAndEventType(String sourceType,String sourceReference,String eventType);
    List<LedgerSourcePosting> findTop200ByOrderByLastAttemptAtDescCreatedAtDesc();
    List<LedgerSourcePosting> findAllBySourceTypeInAndEventTypeIn(Collection<String> sourceTypes,Collection<String> eventTypes);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from LedgerSourcePosting p where p.id=:id")
    Optional<LedgerSourcePosting> findByIdForUpdate(@Param("id") UUID id);
}
