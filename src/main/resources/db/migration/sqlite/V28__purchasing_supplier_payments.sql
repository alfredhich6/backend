CREATE TABLE supplier_payments (
 id BLOB NOT NULL PRIMARY KEY,
 supplier_id BLOB NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
 payment_date DATE NOT NULL,
 currency VARCHAR(3) NOT NULL,
 method VARCHAR(24) NOT NULL,
 amount NUMERIC(18,2) NOT NULL CHECK(amount > 0),
 reference VARCHAR(120),
 notes VARCHAR(1000),
 recorded_at TIMESTAMP NOT NULL,
 recorded_by VARCHAR(32) NOT NULL,
 request_key VARCHAR(64) NOT NULL UNIQUE,
 payload_fingerprint VARCHAR(64) NOT NULL
);
CREATE INDEX idx_supplier_payments_supplier_date ON supplier_payments(supplier_id, payment_date DESC);
CREATE TABLE supplier_payment_allocations (
 id BLOB NOT NULL PRIMARY KEY,
 payment_id BLOB NOT NULL REFERENCES supplier_payments(id) ON DELETE RESTRICT,
 supplier_invoice_id BLOB NOT NULL REFERENCES supplier_invoices(id) ON DELETE RESTRICT,
 line_number INTEGER NOT NULL,
 amount NUMERIC(18,2) NOT NULL CHECK(amount > 0),
 CONSTRAINT uq_supplier_payment_invoice UNIQUE(payment_id, supplier_invoice_id)
);
CREATE INDEX idx_supplier_payment_allocations_invoice ON supplier_payment_allocations(supplier_invoice_id);
