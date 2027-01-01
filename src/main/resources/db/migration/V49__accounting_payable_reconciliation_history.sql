CREATE TABLE payable_reconciliation_snapshots (
    id UUID PRIMARY KEY,
    as_of_date DATE NOT NULL,
    captured_at TIMESTAMP WITH TIME ZONE NOT NULL,
    captured_by VARCHAR(100) NOT NULL,
    snapshot_json TEXT NOT NULL
);

CREATE INDEX idx_payable_reconciliation_snapshots_captured
    ON payable_reconciliation_snapshots (captured_at DESC);
