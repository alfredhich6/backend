package com.aicafe.accounting;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccount {
    @Id @GeneratedValue private UUID id;
    @Column(name = "account_code", nullable = false, length = 32) private String accountCode;
    @Column(nullable = false, length = 120) private String name;
    @Column(length = 500) private String description;
    @Enumerated(EnumType.STRING) @Column(name = "account_type", nullable = false, length = 24)
    private LedgerAccountType accountType;
    @Column(nullable = false) private boolean active;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "created_by", nullable = false, length = 32) private String createdBy;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Column(name = "updated_by", nullable = false, length = 32) private String updatedBy;
    @Version private Long version;

    protected LedgerAccount() {}

    public LedgerAccount(String accountCode, String name, String description,
            LedgerAccountType accountType, String actor) {
        this.accountCode = nextCode;
        this.name = clean(name);
        this.description = clean(description);
        this.accountType = accountType;
        this.active = true;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        this.createdBy = actor;
        this.updatedBy = actor;
    }

    public void update(String accountCode, String name, String description,
            LedgerAccountType accountType, boolean hasPostings, String actor) {
        LedgerAccountType nextType = accountType == null ? this.accountType : accountType;
        if (hasPostings && nextType != this.accountType)
            throw new IllegalStateException("Account type cannot change after journal entries have been posted");
        String nextCode = clean(accountCode).toUpperCase(java.util.Locale.ROOT);
        if (hasPostings && !nextCode.equals(this.accountCode))
            throw new IllegalStateException("Account code cannot change after journal entries have been posted");
        this.accountCode = clean(accountCode).toUpperCase(java.util.Locale.ROOT);
        this.name = clean(name);
        this.description = clean(description);
        this.accountType = nextType;
        this.updatedAt = Instant.now();
        this.updatedBy = actor;
    }

    public void setActive(boolean active, String actor) {
        this.active = active;
        this.updatedAt = Instant.now();
        this.updatedBy = actor;
    }

    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public String getAccountCode() { return accountCode; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public LedgerAccountType getAccountType() { return accountType; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
