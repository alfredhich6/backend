CREATE TABLE ledger_source_postings (
    id UUID PRIMARY KEY,
    source_type VARCHAR(24) NOT NULL CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND')),
    source_reference VARCHAR(120) NOT NULL,
    event_type VARCHAR(24) NOT NULL CHECK (event_type IN ('COMPLETION','REFUND')),
    currency VARCHAR(3),
    status VARCHAR(16) NOT NULL CHECK (status IN ('POSTED','BLOCKED','EXCLUDED')),
    journal_entry_id UUID UNIQUE REFERENCES journal_entries(id),
    payload_fingerprint VARCHAR(64) NOT NULL,
    detail VARCHAR(500),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    last_attempt_at TIMESTAMPTZ,
    last_attempt_by VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_ledger_source_event UNIQUE(source_type, source_reference, event_type)
);
CREATE INDEX idx_ledger_source_posting_status ON ledger_source_postings(status, last_attempt_at DESC);
CREATE INDEX idx_ledger_source_posting_source ON ledger_source_postings(source_type, source_reference);

CREATE TABLE ledger_source_posting_attempts (
    id UUID PRIMARY KEY,
    posting_id UUID NOT NULL REFERENCES ledger_source_postings(id) ON DELETE CASCADE,
    attempt_number INTEGER NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('POSTED','BLOCKED','EXCLUDED')),
    detail VARCHAR(500),
    attempted_at TIMESTAMPTZ NOT NULL,
    attempted_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_ledger_source_attempt_number UNIQUE(posting_id, attempt_number)
);
CREATE INDEX idx_ledger_source_attempts_posting ON ledger_source_posting_attempts(posting_id, attempt_number);
