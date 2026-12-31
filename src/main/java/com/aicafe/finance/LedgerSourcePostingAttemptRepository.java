package com.aicafe.finance;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerSourcePostingAttemptRepository extends JpaRepository<LedgerSourcePostingAttempt,UUID> {
    List<LedgerSourcePostingAttempt> findAllByPosting_IdOrderByAttemptNumberAsc(UUID postingId);
}
