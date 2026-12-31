CREATE TABLE ledger_accounts (
    id BLOB PRIMARY KEY NOT NULL,
    account_code TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    account_type TEXT NOT NULL CHECK (account_type IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_balance TEXT NOT NULL CHECK (normal_balance IN ('DEBIT','CREDIT')),
    currency TEXT,
    system_account INTEGER NOT NULL DEFAULT 0 CHECK (system_account IN (0,1)),
    active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at TEXT NOT NULL,
    created_by TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    updated_by TEXT NOT NULL
);
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));
CREATE TABLE journal_entries (
    id BLOB PRIMARY KEY NOT NULL,
    effective_date TEXT NOT NULL,
    currency TEXT NOT NULL CHECK (length(currency) = 3 AND currency = upper(currency)),
    description TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('DRAFT','POSTED')),
    source_type TEXT NOT NULL,
    source_reference TEXT,
    request_id BLOB NOT NULL UNIQUE,
    request_fingerprint TEXT NOT NULL,
    created_at TEXT NOT NULL,
    created_by TEXT NOT NULL,
    posted_at TEXT,
    posted_by TEXT,
    reversal_of_id BLOB UNIQUE,
    reversed_by_id BLOB UNIQUE,
    FOREIGN KEY (reversal_of_id) REFERENCES journal_entries(id),
    FOREIGN KEY (reversed_by_id) REFERENCES journal_entries(id)
);
CREATE INDEX idx_journal_entries_effective_date ON journal_entries(effective_date, status);
CREATE INDEX idx_journal_entries_source ON journal_entries(source_type, source_reference);
CREATE TABLE journal_lines (
    id BLOB PRIMARY KEY NOT NULL,
    journal_entry_id BLOB NOT NULL,
    ledger_account_id BLOB NOT NULL,
    line_number INTEGER NOT NULL,
    description TEXT,
    debit_amount NUMERIC NOT NULL DEFAULT 0 CHECK (debit_amount >= 0),
    credit_amount NUMERIC NOT NULL DEFAULT 0 CHECK (credit_amount >= 0),
    FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id) ON DELETE CASCADE,
    FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts(id),
    UNIQUE(journal_entry_id, line_number),
    CHECK ((debit_amount > 0 AND credit_amount = 0) OR (credit_amount > 0 AND debit_amount = 0))
);
CREATE INDEX idx_journal_lines_account ON journal_lines(ledger_account_id, journal_entry_id);
