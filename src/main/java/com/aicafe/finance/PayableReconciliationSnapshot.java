package com.aicafe.finance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "payable_reconciliation_snapshots")
public class PayableReconciliationSnapshot {
    @Id
    private UUID id;
    @Convert(converter = LocalDateStringConverter.class)
    @Column(name = "as_of_date", nullable = false, length = 10)
    private LocalDate asOfDate;
    @Convert(converter = InstantStringConverter.class)
    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;
    @Column(name = "captured_by", nullable = false, length = 100)
    private String capturedBy;
    @Column(name = "snapshot_json", nullable = false, columnDefinition = "TEXT")
    private String snapshotJson;

    protected PayableReconciliationSnapshot() {}

    public PayableReconciliationSnapshot(LocalDate asOfDate, String capturedBy, String snapshotJson) {
        this.id = UUID.randomUUID();
        this.asOfDate = asOfDate;
        this.capturedAt = Instant.now();
        this.capturedBy = capturedBy;
        this.snapshotJson = snapshotJson;
    }

    public UUID getId() { return id; }
    public LocalDate getAsOfDate() { return asOfDate; }
    public Instant getCapturedAt() { return capturedAt; }
    public String getCapturedBy() { return capturedBy; }
    public String getSnapshotJson() { return snapshotJson; }
}
