CREATE TABLE ledger_accounts (
    id UUID PRIMARY KEY,
    account_code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    account_type VARCHAR(16) NOT NULL CHECK (account_type IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_balance VARCHAR(6) NOT NULL CHECK (normal_balance IN ('DEBIT','CREDIT')),
    currency VARVARCHAR(3),
    system_account BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at VARCHAR(40) NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    updated_at VARCHAR(40) NOT NULL,
    updated_by VARCHAR(100) NOT NULL
);
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));
CREATE UNIQUE INDEX uq_ledger_accounts_code_ci ON ledger_accounts(LOWER(account_code));
CREATE TABLE journal_entries (
    id UUID PRIMARY KEY,
    effective_date VARCHAR(10) NOT NULL,
    currency VARVARCHAR(3) NOT NULL,
    description VARCHAR(500) NOT NULL,
    status VARCHAR(8) NOT NULL CHECK (status IN ('DRAFT','POSTED')),
    source_type VARCHAR(32) NOT NULL,
    source_reference VARCHAR(120),
    request_id UUID NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at VARCHAR(40) NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    posted_at VARCHAR(40),
    posted_by VARCHAR(100),
    reversal_of_id UUID UNIQUE REFERENCES journal_entries(id),
    reversed_by_id UUID UNIQUE REFERENCES journal_entries(id),
    CHECK (currency = upper(currency))
);
CREATE INDEX idx_journal_entries_effective_date ON journal_entries(effective_date, status);
CREATE INDEX idx_journal_entries_source ON journal_entries(source_type, source_reference);
CREATE TABLE journal_lines (
    id UUID PRIMARY KEY,
    journal_entry_id UUID NOT NULL REFERENCES journal_entries(id) ON DELETE CASCADE,
    ledger_account_id UUID NOT NULL REFERENCES ledger_accounts(id),
    line_number INTEGER NOT NULL,
    description VARCHAR(300),
    debit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (debit_amount >= 0),
    credit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (credit_amount >= 0),
    UNIQUE(journal_entry_id, line_number),
    CHECK ((debit_amount > 0 AND credit_amount = 0) OR (credit_amount > 0 AND debit_amount = 0))
);
CREATE INDEX idx_journal_lines_account ON journal_lines(ledger_account_id, journal_entry_id);
