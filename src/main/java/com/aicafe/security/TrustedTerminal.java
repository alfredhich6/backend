package com.aicafe.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trusted_terminals")
public class TrustedTerminal {
    @Id
    private UUID id;
    @Column(nullable = false, length = 80)
    private String label;
    @Column(name = "assigned_staff_user_id", nullable = false)
    private UUID assignedStaffUserId;
    @Column(name = "authorized_by_user_id", nullable = false)
    private UUID authorizedByUserId;
    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "last_used_at")
    private Instant lastUsedAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected TrustedTerminal() {}

    public TrustedTerminal(String label, UUID assignedStaffUserId, UUID authorizedByUserId,
                           String tokenHash, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.label = label;
        this.assignedStaffUserId = assignedStaffUserId;
        this.authorizedByUserId = authorizedByUserId;
        this.tokenHash = tokenHash;
        this.createdAt = Instant.now();
        this.expiresAt = expiresAt;
    }

    public UUID getId() { return id; }
    public String getLabel() { return label; }
    public UUID getAssignedStaffUserId() { return assignedStaffUserId; }
    public UUID getAuthorizedByUserId() { return authorizedByUserId; }
    public String getTokenHash() { return tokenHash; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public boolean isRevoked() { return revokedAt != null; }
    public void markUsed(Instant at) { this.lastUsedAt = at; }
    public void revoke(Instant at) { if (revokedAt == null) revokedAt = at; }
}