CREATE TABLE ledger_account_mapping_versions (
    id TEXT PRIMARY KEY NOT NULL,
    mapping_key TEXT NOT NULL,
    account_id TEXT NOT NULL,
    effective_from TEXT NOT NULL,
    reason TEXT NOT NULL,
    request_id TEXT NOT NULL UNIQUE,
    request_fingerprint TEXT NOT NULL,
    created_at TEXT NOT NULL,
    created_by TEXT NOT NULL,
    FOREIGN KEY (account_id) REFERENCES ledger_accounts(id),
    UNIQUE(mapping_key, effective_from)
);
CREATE INDEX idx_ledger_mapping_effective ON ledger_account_mapping_versions(mapping_key, effective_from DESC);
CREATE INDEX idx_ledger_mapping_account ON ledger_account_mapping_versions(account_id);

CREATE TABLE ledger_opening_balance_batches (
    id TEXT PRIMARY KEY NOT NULL,
    effective_date TEXT NOT NULL,
    currency TEXT NOT NULL CHECK (length(currency) = 3 AND currency = upper(currency)),
    evidence TEXT NOT NULL,
    journal_entry_id TEXT NOT NULL UNIQUE,
    request_id TEXT NOT NULL UNIQUE,
    request_fingerprint TEXT NOT NULL,
    created_at TEXT NOT NULL,
    created_by TEXT NOT NULL,
    FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id),
    UNIQUE(currency)
);
CREATE INDEX idx_ledger_opening_date ON ledger_opening_balance_batches(effective_date DESC);
