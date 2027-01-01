package com.aicafe.finance;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="ledger_source_posting_attempts",uniqueConstraints=@UniqueConstraint(name="uq_ledger_source_attempt_number",columnNames={"posting_id","attempt_number"}))
public class LedgerSourcePostingAttempt {
    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name="id", length=36)
    private UUID id;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="posting_id",nullable=false) private LedgerSourcePosting posting;
    @Column(name="attempt_number",nullable=false) private int attemptNumber;
    @Column(nullable=false,length=16) private String outcome;
    @Column(length=500) private String detail;
    @Convert(converter=InstantStringConverter.class) @Column(name="attempted_at",nullable=false) private Instant attemptedAt;
    @Column(name="attempted_by",nullable=false,length=100) private String attemptedBy;
    protected LedgerSourcePostingAttempt() {}
    public LedgerSourcePostingAttempt(LedgerSourcePosting posting,int number,String outcome,String detail,String actor) {
        this.id=UUID.randomUUID();this.posting=posting;this.attemptNumber=number;this.outcome=outcome;
        this.detail=detail==null?null:detail.substring(0,Math.min(500,detail.length()));this.attemptedAt=Instant.now();this.attemptedBy=actor;
    }
    public UUID getId(){return id;} public int getAttemptNumber(){return attemptNumber;} public String getOutcome(){return outcome;}
    public String getDetail(){return detail;} public Instant getAttemptedAt(){return attemptedAt;} public String getAttemptedBy(){return attemptedBy;}
}
