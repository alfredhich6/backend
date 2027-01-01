CREATE TABLE ledger_source_postings (
    id BLOB PRIMARY KEY NOT NULL,
    source_type TEXT NOT NULL CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND')),
    source_reference TEXT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('COMPLETION','REFUND')),
    currency TEXT,
    status TEXT NOT NULL CHECK (status IN ('POSTED','BLOCKED','EXCLUDED')),
    journal_entry_id BLOB UNIQUE,
    payload_fingerprint TEXT NOT NULL,
    detail TEXT,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    last_attempt_at TEXT,
    last_attempt_by TEXT,
    created_at TEXT NOT NULL,
    created_by TEXT NOT NULL,
    FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id),
    UNIQUE(source_type, source_reference, event_type)
);
CREATE INDEX idx_ledger_source_posting_status ON ledger_source_postings(status, last_attempt_at DESC);
CREATE INDEX idx_ledger_source_posting_source ON ledger_source_postings(source_type, source_reference);

CREATE TABLE ledger_source_posting_attempts (
    id BLOB PRIMARY KEY NOT NULL,
    posting_id BLOB NOT NULL,
    attempt_number INTEGER NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('POSTED','BLOCKED','EXCLUDED')),
    detail TEXT,
    attempted_at TEXT NOT NULL,
    attempted_by TEXT NOT NULL,
    FOREIGN KEY (posting_id) REFERENCES ledger_source_postings(id) ON DELETE CASCADE,
    UNIQUE(posting_id, attempt_number)
);
CREATE INDEX idx_ledger_source_attempts_posting ON ledger_source_posting_attempts(posting_id, attempt_number);
