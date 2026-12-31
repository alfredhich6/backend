package com.aicafe.finance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name="journal_entries")
public class JournalEntry {
    @Id private UUID id;
    @Convert(converter=LocalDateStringConverter.class) @Column(name="effective_date",nullable=false,length=10) private LocalDate effectiveDate;
    @Column(nullable=false,length=3) private String currency;
    @Column(nullable=false,length=500) private String description;
    @Column(nullable=false,length=8) private String status;
    @Column(name="source_type",nullable=false,length=32) private String sourceType;
    @Column(name="source_reference",length=120) private String sourceReference;
    @Column(name="request_id",nullable=false,unique=true) private UUID requestId;
    @Column(name="request_fingerprint",nullable=false,length=64) private String requestFingerprint;
    @Convert(converter=InstantStringConverter.class) @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="created_by",nullable=false,length=100) private String createdBy;
    @Convert(converter=InstantStringConverter.class) @Column(name="posted_at") private Instant postedAt;
    @Column(name="posted_by",length=100) private String postedBy;
    @Column(name="reversal_of_id",unique=true) private UUID reversalOfId;
    @Column(name="reversed_by_id",unique=true) private UUID reversedById;
    @OneToMany(mappedBy="journalEntry",cascade=CascadeType.ALL,orphanRemoval=true,fetch=FetchType.EAGER)
    @OrderBy("lineNumber ASC") private List<JournalLine> lines=new ArrayList<>();
    protected JournalEntry() {}
    public JournalEntry(LocalDate date,String currency,String description,String sourceType,String sourceReference,
        UUID requestId,String fingerprint,String actor,List<JournalLine> lines) {
        this.id=UUID.randomUUID(); this.effectiveDate=date; this.currency=currency; this.description=description.trim();
        this.status="DRAFT"; this.sourceType=sourceType; this.sourceReference=sourceReference;
        this.requestId=requestId; this.requestFingerprint=fingerprint; this.createdAt=Instant.now(); this.createdBy=actor;
        int n=1; for(JournalLine line:lines){line.attach(this,n++);this.lines.add(line);}
    }
    public void post(String actor){if(!"DRAFT".equals(status)) throw new IllegalStateException("Only drafts can be posted");this.status="POSTED";this.postedAt=Instant.now();this.postedBy=actor;}
    public void markReversedBy(UUID id){if(!"POSTED".equals(status)||reversedById!=null)throw new IllegalStateException("Journal is not reversible");this.reversedById=id;}
    public void setReversalOfId(UUID id){this.reversalOfId=id;}
    public UUID getId(){return id;} public LocalDate getEffectiveDate(){return effectiveDate;} public String getCurrency(){return currency;}
    public String getDescription(){return description;} public String getStatus(){return status;} public String getSourceType(){return sourceType;}
    public String getSourceReference(){return sourceReference;} public UUID getRequestId(){return requestId;}
    public String getRequestFingerprint(){return requestFingerprint;} public Instant getCreatedAt(){return createdAt;}
    public String getCreatedBy(){return createdBy;} public Instant getPostedAt(){return postedAt;} public String getPostedBy(){return postedBy;}
    public UUID getReversalOfId(){return reversalOfId;} public UUID getReversedById(){return reversedById;} public List<JournalLine> getLines(){return lines;}
}
