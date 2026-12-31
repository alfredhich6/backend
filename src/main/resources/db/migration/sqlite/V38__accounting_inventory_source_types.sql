CREATE TABLE ledger_source_postings_new (
    id TEXT PRIMARY KEY NOT NULL,
    source_type TEXT NOT NULL CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND','ORDER_COGS','INVENTORY_EVENT')),
    source_reference TEXT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('COMPLETION','REFUND','INVENTORY_COGS','INVENTORY_VALUATION')),
    currency TEXT,
    status TEXT NOT NULL CHECK (status IN ('POSTED','BLOCKED','EXCLUDED')),
    journal_entry_id TEXT UNIQUE,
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
INSERT INTO ledger_source_postings_new
    (id,source_type,source_reference,event_type,currency,status,journal_entry_id,payload_fingerprint,detail,attempt_count,last_attempt_at,last_attempt_by,created_at,created_by)
SELECT id,source_type,source_reference,event_type,currency,status,journal_entry_id,payload_fingerprint,detail,attempt_count,last_attempt_at,last_attempt_by,created_at,created_by
FROM ledger_source_postings;

CREATE TABLE ledger_source_posting_attempts_new (
    id TEXT PRIMARY KEY NOT NULL,
    posting_id TEXT NOT NULL,
    attempt_number INTEGER NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('POSTED','BLOCKED','EXCLUDED')),
    detail TEXT,
    attempted_at TEXT NOT NULL,
    attempted_by TEXT NOT NULL,
    FOREIGN KEY (posting_id) REFERENCES ledger_source_postings_new(id) ON DELETE CASCADE,
    UNIQUE(posting_id, attempt_number)
);
INSERT INTO ledger_source_posting_attempts_new
    (id,posting_id,attempt_number,outcome,detail,attempted_at,attempted_by)
SELECT id,posting_id,attempt_number,outcome,detail,attempted_at,attempted_by
FROM ledger_source_posting_attempts;

DROP TABLE ledger_source_posting_attempts;
DROP TABLE ledger_source_postings;
ALTER TABLE ledger_source_postings_new RENAME TO ledger_source_postings;
ALTER TABLE ledger_source_posting_attempts_new RENAME TO ledger_source_posting_attempts;

CREATE INDEX idx_ledger_source_posting_status ON ledger_source_postings(status, last_attempt_at DESC);
CREATE INDEX idx_ledger_source_posting_source ON ledger_source_postings(source_type, source_reference);
CREATE INDEX idx_ledger_source_attempts_posting ON ledger_source_posting_attempts(posting_id, attempt_number);

CREATE INDEX idx_inventory_valuation_source_event ON inventory_valuation_events(reference, event_type, recorded_at);
