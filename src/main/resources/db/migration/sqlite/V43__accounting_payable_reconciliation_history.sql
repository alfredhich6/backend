CREATE TABLE payable_reconciliation_snapshots (
    id BLOB PRIMARY KEY NOT NULL,
    as_of_date TEXT NOT NULL,
    captured_at TEXT NOT NULL,
    captured_by TEXT NOT NULL,
    snapshot_json TEXT NOT NULL
);

CREATE INDEX idx_payable_reconciliation_snapshots_captured
    ON payable_reconciliation_snapshots (captured_at DESC);
