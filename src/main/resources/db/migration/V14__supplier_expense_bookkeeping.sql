CREATE TABLE suppliers (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    contact_name VARCHAR(100),
    email VARCHAR(254),
    phone VARCHAR(40),
    address VARCHAR(300),
    tax_identifier VARCHAR(80),
    notes VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE UNIQUE INDEX uq_suppliers_name_ci ON suppliers(LOWER(name));

CREATE TABLE expense_bills (
    id UUID PRIMARY KEY,
    supplier_id UUID REFERENCES suppliers(id) ON DELETE RESTRICT,
    invoice_number VARCHAR(100),
    description VARCHAR(500) NOT NULL,
    category VARCHAR(60) NOT NULL,
    incurred_date DATE NOT NULL,
    due_date DATE,
    currency VARCHAR(3) NOT NULL,
    net_amount NUMERIC(12,2) NOT NULL CHECK (net_amount >= 0),
    tax_amount NUMERIC(12,2) NOT NULL CHECK (tax_amount >= 0),
    gross_amount NUMERIC(12,2) NOT NULL CHECK (gross_amount >= 0 AND gross_amount = net_amount + tax_amount),
    recurring BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('OPEN', 'PARTIALLY_PAID', 'PAID')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by VARCHAR(32) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_expense_bills_incurred_date ON expense_bills(incurred_date DESC);
CREATE INDEX idx_expense_bills_due_date ON expense_bills(due_date);
CREATE INDEX idx_expense_bills_supplier ON expense_bills(supplier_id);

CREATE TABLE expense_payments (
    id UUID PRIMARY KEY,
    expense_id UUID NOT NULL REFERENCES expense_bills(id) ON DELETE RESTRICT,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    paid_at TIMESTAMP WITH TIME ZONE NOT NULL,
    method VARCHAR(24) NOT NULL CHECK (method IN ('CASH', 'CARD', 'BANK_TRANSFER', 'OTHER')),
    reference VARCHAR(120),
    note VARCHAR(500),
    recorded_by VARCHAR(32) NOT NULL
);
CREATE INDEX idx_expense_payments_expense ON expense_payments(expense_id, paid_at);
