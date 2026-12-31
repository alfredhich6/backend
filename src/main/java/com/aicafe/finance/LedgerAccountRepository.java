package com.aicafe.finance;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount,UUID>{
 Optional<LedgerAccount> findByAccountCodeIgnoreCase(String code);
 List<LedgerAccount> findAllByOrderByAccountCodeAsc();
}
