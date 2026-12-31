package com.aicafe.accounting;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {
    List<LedgerAccount> findAllByOrderByAccountCodeAsc();
    boolean existsByAccountCodeIgnoreCase(String accountCode);
}
