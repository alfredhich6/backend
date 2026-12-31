CREATE TABLE supplier_credit_notes (
 id UUID PRIMARY KEY,
 supplier_id UUID NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
 supplier_invoice_id UUID NOT NULL REFERENCES supplier_invoices(id) ON DELETE RESTRICT,
 credit_note_number VARCHAR(120) NOT NULL,
 credit_date DATE NOT NULL,
 currency VARCHAR(3) NOT NULL,
 status VARCHAR(24) NOT NULL,
 tax_credit_amount NUMERIC(18,2) NOT NULL,
 total_credit_amount NUMERIC(18,2) NOT NULL,
 notes VARCHAR(1000),
 void_reason VARCHAR(500),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_by VARCHAR(32) NOT NULL,
 recorded_at TIMESTAMP WITH TIME ZONE,
 CONSTRAINT uq_supplier_credit_note_number UNIQUE(supplier_id, credit_note_number)
);
CREATE UNIQUE INDEX uq_supplier_credit_note_number_ci ON supplier_credit_notes(supplier_id, lower(credit_note_number));
CREATE INDEX idx_supplier_credit_notes_invoice ON supplier_credit_notes(supplier_invoice_id, created_at DESC);
CREATE TABLE supplier_credit_note_lines (
 id UUID PRIMARY KEY,
 credit_note_id UUID NOT NULL REFERENCES supplier_credit_notes(id) ON DELETE CASCADE,
 supplier_invoice_line_id UUID NOT NULL REFERENCES supplier_invoice_lines(id) ON DELETE RESTRICT,
 line_number INTEGER NOT NULL,
 description VARCHAR(200) NOT NULL,
 unit VARCHAR(30) NOT NULL,
 credited_quantity NUMERIC(18,6) NOT NULL CHECK(credited_quantity >= 0),
 credit_amount NUMERIC(18,2) NOT NULL CHECK(credit_amount >= 0),
 CONSTRAINT uq_supplier_credit_note_invoice_line UNIQUE(credit_note_id, supplier_invoice_line_id)
);
CREATE INDEX idx_supplier_credit_note_lines_invoice_line ON supplier_credit_note_lines(supplier_invoice_line_id);
