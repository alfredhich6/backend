package com.aicafe.security;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TrustedTerminalRepository extends JpaRepository<TrustedTerminal, UUID> {
    Optional<TrustedTerminal> findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(String tokenHash, Instant now);
    List<TrustedTerminal> findAllByOrderByCreatedAtDesc();
}