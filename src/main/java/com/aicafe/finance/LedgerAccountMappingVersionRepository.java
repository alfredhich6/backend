package com.aicafe.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerAccountMappingVersionRepository extends JpaRepository<LedgerAccountMappingVersion,UUID> {
    Optional<LedgerAccountMappingVersion> findByRequestId(UUID requestId);
    Optional<LedgerAccountMappingVersion> findFirstByMappingKeyOrderByEffectiveFromDesc(String mappingKey);
    Optional<LedgerAccountMappingVersion> findFirstByMappingKeyAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(String mappingKey,java.time.LocalDate asOf);
    List<LedgerAccountMappingVersion> findAllByOrderByMappingKeyAscEffectiveFromDesc();
    @Query("select (count(m)>0) from LedgerAccountMappingVersion m where m.account.id=:accountId and m.effectiveFrom=(select max(m2.effectiveFrom) from LedgerAccountMappingVersion m2 where m2.mappingKey=m.mappingKey and m2.effectiveFrom<=:asOf) and m.effectiveFrom<=:asOf")
    boolean existsCurrentMappingForAccount(@Param("accountId") UUID accountId,@Param("asOf") java.time.LocalDate asOf);

}
