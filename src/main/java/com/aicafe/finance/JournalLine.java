package com.aicafe.finance;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name="journal_lines")
public class JournalLine {
    @Id private UUID id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="journal_entry_id",nullable=false) private JournalEntry journalEntry;
    @ManyToOne(fetch=FetchType.EAGER,optional=false) @JoinColumn(name="ledger_account_id",nullable=false) private LedgerAccount account;
    @Column(name="line_number",nullable=false) private int lineNumber;
    @Column(length=300) private String description;
    @Column(name="debit_amount",nullable=false,precision=18,scale=2) private BigDecimal debitAmount;
    @Column(name="credit_amount",nullable=false,precision=18,scale=2) private BigDecimal creditAmount;
    protected JournalLine(){}
    public JournalLine(LedgerAccount account,String description,BigDecimal debit,BigDecimal credit){
        this.id=UUID.randomUUID();this.account=account;this.description=description;
        this.debitAmount=debit;this.creditAmount=credit;
    }
    void attach(JournalEntry entry,int number){this.journalEntry=entry;this.lineNumber=number;}
    public UUID getId(){return id;} public LedgerAccount getAccount(){return account;} public int getLineNumber(){return lineNumber;}
    public String getDescription(){return description;} public BigDecimal getDebitAmount(){return debitAmount;} public BigDecimal getCreditAmount(){return creditAmount;}
}
