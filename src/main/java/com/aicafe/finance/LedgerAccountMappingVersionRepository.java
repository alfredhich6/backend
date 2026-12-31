package com.aicafe.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerAccountMappingVersionRepository extends JpaRepository<LedgerAccountMappingVersion,UUID> {
    Optional<LedgerAccountMappingVersion> findByRequestId(UUID requestId);
    Optional<LedgerAccountMappingVersion> findFirstByMappingKeyOrderByEffectiveFromDesc(String mappingKey);
    List<LedgerAccountMappingVersion> findAllByOrderByMappingKeyAscEffectiveFromDesc();
}
