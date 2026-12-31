CREATE TABLE ledger_account_mapping_versions (
    id UUID PRIMARY KEY,
    mapping_key VARCHAR(64) NOT NULL,
    account_id UUID NOT NULL REFERENCES ledger_accounts(id),
    effective_from DATE NOT NULL,
    reason VARCHAR(300) NOT NULL,
    request_id UUID NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_ledger_mapping_key_effective UNIQUE(mapping_key, effective_from)
);
CREATE INDEX idx_ledger_mapping_effective ON ledger_account_mapping_versions(mapping_key, effective_from DESC);
CREATE INDEX idx_ledger_mapping_account ON ledger_account_mapping_versions(account_id);

CREATE TABLE ledger_opening_balance_batches (
    id UUID PRIMARY KEY,
    effective_date DATE NOT NULL,
    currency VARCHAR(3) NOT NULL CHECK (currency = upper(currency)),
    evidence VARCHAR(500) NOT NULL,
    journal_entry_id UUID NOT NULL UNIQUE REFERENCES journal_entries(id),
    request_id UUID NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_ledger_opening_currency UNIQUE(currency)
);
CREATE INDEX idx_ledger_opening_date ON ledger_opening_balance_batches(effective_date DESC);
