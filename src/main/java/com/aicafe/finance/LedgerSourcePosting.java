package com.aicafe.finance;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="ledger_source_postings",uniqueConstraints=@UniqueConstraint(name="uq_ledger_source_event",columnNames={"source_type","source_reference","event_type"}))
public class LedgerSourcePosting {
    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="id", length=36)
    private UUID id;
    @Column(name="source_type",nullable=false,length=24) private String sourceType;
    @Column(name="source_reference",nullable=false,length=120) private String sourceReference;
    @Column(name="event_type",nullable=false,length=24) private String eventType;
    @Column(length=3) private String currency;
    @Column(nullable=false,length=16) private String status;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="journal_entry_id",unique=true,length=36)
    private UUID journalEntryId;
    @Column(name="payload_fingerprint",nullable=false,length=64) private String payloadFingerprint;
    @Column(length=500) private String detail;
    @Column(name="attempt_count",nullable=false) private int attemptCount;
    @Convert(converter=InstantStringConverter.class) @Column(name="last_attempt_at") private Instant lastAttemptAt;
    @Column(name="last_attempt_by",length=100) private String lastAttemptBy;
    @Convert(converter=InstantStringConverter.class) @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="created_by",nullable=false,length=100) private String createdBy;
    protected LedgerSourcePosting() {}
    public LedgerSourcePosting(String sourceType,String sourceReference,String eventType,String currency,String fingerprint,String actor) {
        this.id=UUID.randomUUID();this.sourceType=sourceType;this.sourceReference=sourceReference;this.eventType=eventType;
        this.currency=currency;this.payloadFingerprint=fingerprint;this.status="BLOCKED";this.attemptCount=0;
        this.createdAt=Instant.now();this.createdBy=actor;
    }
    public void recordAttempt(String outcome,String detail,String actor) {
        this.status=outcome;this.detail=detail==null?null:detail.substring(0,Math.min(500,detail.length()));
        this.attemptCount++;this.lastAttemptAt=Instant.now();this.lastAttemptBy=actor;
    }
    public void markPosted(UUID journalId,String actor) {
        this.journalEntryId=journalId;recordAttempt("POSTED",null,actor);
    }
    public UUID getId(){return id;} public String getSourceType(){return sourceType;} public String getSourceReference(){return sourceReference;}
    public String getEventType(){return eventType;} public String getCurrency(){return currency;} public String getStatus(){return status;}
    public UUID getJournalEntryId(){return journalEntryId;} public String getPayloadFingerprint(){return payloadFingerprint;}
    public String getDetail(){return detail;} public int getAttemptCount(){return attemptCount;} public Instant getLastAttemptAt(){return lastAttemptAt;}
    public String getLastAttemptBy(){return lastAttemptBy;} public Instant getCreatedAt(){return createdAt;} public String getCreatedBy(){return createdBy;}
}
