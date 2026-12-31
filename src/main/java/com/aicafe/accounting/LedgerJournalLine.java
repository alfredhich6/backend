package com.aicafe.accounting;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "ledger_journal_lines")
public class LedgerJournalLine {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "journal_id", nullable = false)
    private LedgerJournal journal;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "account_id", nullable = false)
    private LedgerAccount account;
    @Column(name = "line_number", nullable = false) private int lineNumber;
    @Column(name = "account_code_snapshot", nullable = false, length = 32) private String accountCodeSnapshot;
    @Column(name = "account_name_snapshot", nullable = false, length = 120) private String accountNameSnapshot;
    @Column(length = 300) private String description;
    @Column(name = "debit_amount", nullable = false, precision = 18, scale = 2) private BigDecimal debitAmount;
    @Column(name = "credit_amount", nullable = false, precision = 18, scale = 2) private BigDecimal creditAmount;

    protected LedgerJournalLine() {}

    public LedgerJournalLine(LedgerAccount account, String description, BigDecimal debitAmount, BigDecimal creditAmount) {
        this.account = account;
        this.accountCodeSnapshot = account.getAccountCode();
        this.accountNameSnapshot = account.getName();
        this.description = description == null || description.isBlank() ? null : description.trim();
        this.debitAmount = debitAmount;
        this.creditAmount = creditAmount;
    }

    void attach(LedgerJournal journal, int lineNumber) {
        this.journal = journal;
        this.lineNumber = lineNumber;
    }

    public UUID getId() { return id; }
    public LedgerJournal getJournal() { return journal; }
    public LedgerAccount getAccount() { return account; }
    public int getLineNumber() { return lineNumber; }
    public String getAccountCodeSnapshot() { return accountCodeSnapshot; }
    public String getAccountNameSnapshot() { return accountNameSnapshot; }
    public String getDescription() { return description; }
    public BigDecimal getDebitAmount() { return debitAmount; }
    public BigDecimal getCreditAmount() { return creditAmount; }
}
