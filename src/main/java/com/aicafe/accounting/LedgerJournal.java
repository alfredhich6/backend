package com.aicafe.accounting;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "ledger_journals")
public class LedgerJournal {
    @Id @GeneratedValue private UUID id;
    @Column(name = "entry_date", nullable = false) private LocalDate entryDate;
    @Column(nullable = false, length = 3) private String currency;
    @Column(nullable = false, length = 500) private String description;
    @Column(nullable = false, length = 500) private String reason;
    @Column(length = 120) private String reference;
    @Column(name = "request_key", nullable = false, length = 64, unique = true) private String requestKey;
    @Column(name = "payload_fingerprint", nullable = false, length = 64) private String payloadFingerprint;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reversal_of_id", unique = true)
    private LedgerJournal reversalOf;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "posted_at", nullable = false) private Instant postedAt;
    @Column(name = "created_by", nullable = false, length = 32) private String createdBy;
    @OneToMany(mappedBy = "journal", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("lineNumber ASC") private List<LedgerJournalLine> lines = new ArrayList<>();

    protected LedgerJournal() {}

    public LedgerJournal(LocalDate entryDate, String currency, String description, String reason,
            String reference, String requestKey, String payloadFingerprint, LedgerJournal reversalOf, String actor) {
        this.entryDate = entryDate;
        this.currency = currency;
        this.description = description.trim();
        this.reason = reason.trim();
        this.reference = clean(reference);
        this.requestKey = requestKey;
        this.payloadFingerprint = payloadFingerprint;
        this.reversalOf = reversalOf;
        this.createdAt = Instant.now();
        this.postedAt = createdAt;
        this.createdBy = actor;
    }

    public void addLines(List<LedgerJournalLine> replacement) {
        lines.clear();
        int number = 1;
        for (LedgerJournalLine line : replacement) {
            line.attach(this, number++);
            lines.add(line);
        }
    }

    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public LocalDate getEntryDate() { return entryDate; }
    public String getCurrency() { return currency; }
    public String getDescription() { return description; }
    public String getReason() { return reason; }
    public String getReference() { return reference; }
    public String getRequestKey() { return requestKey; }
    public String getPayloadFingerprint() { return payloadFingerprint; }
    public LedgerJournal getReversalOf() { return reversalOf; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPostedAt() { return postedAt; }
    public String getCreatedBy() { return createdBy; }
    public List<LedgerJournalLine> getLines() { return List.copyOf(lines); }
}
