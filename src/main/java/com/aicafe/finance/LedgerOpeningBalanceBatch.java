package com.aicafe.finance;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name="ledger_opening_balance_batches",uniqueConstraints=@UniqueConstraint(name="uq_ledger_opening_currency",columnNames="currency"))
public class LedgerOpeningBalanceBatch {
    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="id", length=36)
    private UUID id;
    @Convert(converter=LocalDateStringConverter.class) @Column(name="effective_date",nullable=false,length=10) private LocalDate effectiveDate;
    @Column(nullable=false,length=3) private String currency;
    @Column(nullable=false,length=500) private String evidence;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="journal_entry_id",nullable=false,unique=true,length=36)
    private UUID journalEntryId;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="request_id",nullable=false,unique=true,length=36)
    private UUID requestId;
    @Column(name="request_fingerprint",nullable=false,length=64) private String requestFingerprint;
    @Convert(converter=InstantStringConverter.class) @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="created_by",nullable=false,length=100) private String createdBy;
    protected LedgerOpeningBalanceBatch() {}
    public LedgerOpeningBalanceBatch(LocalDate date,String currency,String evidence,UUID journalId,UUID requestId,String fingerprint,String actor) {
        this.id=UUID.randomUUID();this.effectiveDate=date;this.currency=currency;this.evidence=evidence.trim();this.journalEntryId=journalId;
        this.requestId=requestId;this.requestFingerprint=fingerprint;this.createdAt=Instant.now();this.createdBy=actor;
    }
    public UUID getId(){return id;} public LocalDate getEffectiveDate(){return effectiveDate;} public String getCurrency(){return currency;}
    public String getEvidence(){return evidence;} public UUID getJournalEntryId(){return journalEntryId;} public UUID getRequestId(){return requestId;}
    public String getRequestFingerprint(){return requestFingerprint;} public Instant getCreatedAt(){return createdAt;} public String getCreatedBy(){return createdBy;}
}
