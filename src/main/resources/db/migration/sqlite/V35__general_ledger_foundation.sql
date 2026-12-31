CREATE TABLE ledger_accounts (
    id BLOB NOT NULL PRIMARY KEY,
    account_code TEXT NOT NULL,
    name TEXT NOT NULL,
    description TEXT,
    account_type TEXT NOT NULL CHECK (account_type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'COST_OF_SALES', 'EXPENSE')),
    active BOOLEAN NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL,
    created_by TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    updated_by TEXT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));

CREATE TABLE ledger_journals (
    id BLOB NOT NULL PRIMARY KEY,
    entry_date DATE NOT NULL,
    currency TEXT NOT NULL CHECK (length(currency) = 3),
    description TEXT NOT NULL,
    reason TEXT NOT NULL,
    reference TEXT,
    request_key TEXT NOT NULL UNIQUE,
    payload_fingerprint TEXT NOT NULL,
    reversal_of_id BLOB REFERENCES ledger_journals(id) ON DELETE RESTRICT,
    created_at TIMESTAMP NOT NULL,
    posted_at TIMESTAMP NOT NULL,
    created_by TEXT NOT NULL
);
CREATE UNIQUE INDEX uq_ledger_journal_reversal ON ledger_journals(reversal_of_id);
CREATE INDEX idx_ledger_journals_entry_date ON ledger_journals(entry_date DESC);

CREATE TABLE ledger_journal_lines (
    id BLOB NOT NULL PRIMARY KEY,
    journal_id BLOB NOT NULL REFERENCES ledger_journals(id) ON DELETE RESTRICT,
    account_id BLOB NOT NULL REFERENCES ledger_accounts(id) ON DELETE RESTRICT,
    line_number INTEGER NOT NULL CHECK (line_number > 0),
    account_code_snapshot TEXT NOT NULL,
    account_name_snapshot TEXT NOT NULL,
    description TEXT,
    debit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (debit_amount >= 0),
    credit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (credit_amount >= 0),
    CONSTRAINT ck_ledger_line_one_side CHECK (
        (debit_amount > 0 AND credit_amount = 0) OR
        (credit_amount > 0 AND debit_amount = 0)
    ),
    CONSTRAINT uq_ledger_journal_line_number UNIQUE (journal_id, line_number)
);
CREATE INDEX idx_ledger_journal_lines_account ON ledger_journal_lines(account_id);
