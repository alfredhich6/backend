CREATE TABLE ledger_accounts (
    id UUID PRIMARY KEY,
    account_code VARCHAR(32) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    account_type VARCHAR(24) NOT NULL CHECK (account_type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'COST_OF_SALES', 'EXPENSE')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(32) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(32) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));

CREATE TABLE ledger_journals (
    id UUID PRIMARY KEY,
    entry_date DATE NOT NULL,
    currency VARCHAR(3) NOT NULL CHECK (length(currency) = 3),
    description VARCHAR(500) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    reference VARCHAR(120),
    request_key VARCHAR(64) NOT NULL UNIQUE,
    payload_fingerprint VARCHAR(64) NOT NULL,
    reversal_of_id UUID REFERENCES ledger_journals(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    posted_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(32) NOT NULL,
    CONSTRAINT uq_ledger_journal_reversal UNIQUE (reversal_of_id)
);
CREATE INDEX idx_ledger_journals_entry_date ON ledger_journals(entry_date DESC);

CREATE TABLE ledger_journal_lines (
    id UUID PRIMARY KEY,
    journal_id UUID NOT NULL REFERENCES ledger_journals(id) ON DELETE RESTRICT,
    account_id UUID NOT NULL REFERENCES ledger_accounts(id) ON DELETE RESTRICT,
    line_number INTEGER NOT NULL CHECK (line_number > 0),
    account_code_snapshot VARCHAR(32) NOT NULL,
    account_name_snapshot VARCHAR(120) NOT NULL,
    description VARCHAR(300),
    debit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (debit_amount >= 0),
    credit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (credit_amount >= 0),
    CONSTRAINT ck_ledger_line_one_side CHECK (
        (debit_amount > 0 AND credit_amount = 0) OR
        (credit_amount > 0 AND debit_amount = 0)
    ),
    CONSTRAINT uq_ledger_journal_line_number UNIQUE (journal_id, line_number)
);
CREATE INDEX idx_ledger_journal_lines_account ON ledger_journal_lines(account_id);
