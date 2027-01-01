package com.aicafe.finance;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name="ledger_account_mapping_versions", uniqueConstraints=@UniqueConstraint(name="uq_ledger_mapping_key_effective",columnNames={"mapping_key","effective_from"}))
public class LedgerAccountMappingVersion {
    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="id", length=36)
    private UUID id;
    @Column(name="mapping_key",nullable=false,length=64) private String mappingKey;
    @ManyToOne(optional=false,fetch=FetchType.EAGER) @JoinColumn(name="account_id",nullable=false) private LedgerAccount account;
    @Convert(converter=LocalDateStringConverter.class) @Column(name="effective_from",nullable=false,length=10) private LocalDate effectiveFrom;
    @Column(nullable=false,length=300) private String reason;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="request_id",nullable=false,unique=true,length=36)
    private UUID requestId;
    @Column(name="request_fingerprint",nullable=false,length=64) private String requestFingerprint;
    @Convert(converter=InstantStringConverter.class) @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="created_by",nullable=false,length=100) private String createdBy;
    protected LedgerAccountMappingVersion() {}
    public LedgerAccountMappingVersion(String key,LedgerAccount account,LocalDate effectiveFrom,String reason,UUID requestId,String fingerprint,String actor) {
        this.id=UUID.randomUUID();this.mappingKey=key;this.account=account;this.effectiveFrom=effectiveFrom;this.reason=reason.trim();
        this.requestId=requestId;this.requestFingerprint=fingerprint;this.createdAt=Instant.now();this.createdBy=actor;
    }
    public UUID getId(){return id;} public String getMappingKey(){return mappingKey;} public LedgerAccount getAccount(){return account;}
    public LocalDate getEffectiveFrom(){return effectiveFrom;} public String getReason(){return reason;} public UUID getRequestId(){return requestId;}
    public String getRequestFingerprint(){return requestFingerprint;} public Instant getCreatedAt(){return createdAt;} public String getCreatedBy(){return createdBy;}
}
