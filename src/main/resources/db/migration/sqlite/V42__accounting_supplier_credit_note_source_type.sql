ALTER TABLE ledger_source_posting_attempts RENAME TO ledger_source_posting_attempts_legacy;
ALTER TABLE ledger_source_postings RENAME TO ledger_source_postings_legacy;

CREATE TABLE ledger_source_postings (
    id BLOB PRIMARY KEY NOT NULL,
    source_type TEXT NOT NULL CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND','INVENTORY_COGS','INVENTORY_ADJUSTMENT','SUPPLIER_INVOICE','SUPPLIER_PAYMENT','EXPENSE_BILL','EXPENSE_PAYMENT','SUPPLIER_CREDIT_NOTE')),
    source_reference TEXT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('COMPLETION','REFUND','SALE_ISSUE','RECEIPT_VALUATION','WASTE','COUNT_ADJUSTMENT','COUNT_GAIN_VALUATION','INVOICE','PAYMENT','BILL','CREDIT_NOTE')),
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
INSERT INTO ledger_source_postings
SELECT id,source_type,source_reference,event_type,currency,status,journal_entry_id,payload_fingerprint,detail,
       attempt_count,last_attempt_at,last_attempt_by,created_at,created_by
FROM ledger_source_postings_legacy;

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
INSERT INTO ledger_source_posting_attempts
SELECT id,posting_id,attempt_number,outcome,detail,attempted_at,attempted_by
FROM ledger_source_posting_attempts_legacy;

DROP TABLE ledger_source_posting_attempts_legacy;
DROP TABLE ledger_source_postings_legacy;
CREATE INDEX idx_ledger_source_posting_status ON ledger_source_postings(status, last_attempt_at DESC);
CREATE INDEX idx_ledger_source_posting_source ON ledger_source_postings(source_type, source_reference);
CREATE INDEX idx_ledger_source_attempts_posting ON ledger_source_posting_attempts(posting_id, attempt_number);
