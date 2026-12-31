CREATE TABLE supplier_invoices (
 id UUID PRIMARY KEY,
 supplier_id UUID NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
 purchase_order_id UUID NOT NULL REFERENCES purchase_orders(id) ON DELETE RESTRICT,
 invoice_number VARCHAR(120) NOT NULL,
 invoice_date DATE NOT NULL,
 due_date DATE,
 currency VARCHAR(3) NOT NULL,
 status VARCHAR(24) NOT NULL,
 subtotal NUMERIC(18,2) NOT NULL,
 tax_amount NUMERIC(18,2) NOT NULL,
 total_amount NUMERIC(18,2) NOT NULL,
 notes VARCHAR(1000),
 void_reason VARCHAR(500),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_by VARCHAR(32) NOT NULL,
 recorded_at TIMESTAMP WITH TIME ZONE,
 CONSTRAINT uq_supplier_invoice_number UNIQUE (supplier_id, invoice_number)
);
CREATE UNIQUE INDEX uq_supplier_invoice_number_ci ON supplier_invoices(supplier_id, lower(invoice_number));
CREATE INDEX idx_supplier_invoices_order ON supplier_invoices(purchase_order_id, created_at DESC);
CREATE INDEX idx_supplier_invoices_status_due ON supplier_invoices(status, due_date);
CREATE TABLE supplier_invoice_lines (
 id UUID PRIMARY KEY,
 invoice_id UUID NOT NULL REFERENCES supplier_invoices(id) ON DELETE CASCADE,
 purchase_order_line_id UUID NOT NULL REFERENCES purchase_order_lines(id) ON DELETE RESTRICT,
 line_number INTEGER NOT NULL,
 description VARCHAR(200) NOT NULL,
 quantity NUMERIC(18,6) NOT NULL CHECK(quantity > 0),
 unit VARCHAR(30) NOT NULL,
 unit_price NUMERIC(14,2) NOT NULL CHECK(unit_price >= 0),
 line_total NUMERIC(18,2) NOT NULL,
 received_quantity_at_record NUMERIC(18,6),
 previously_invoiced_quantity NUMERIC(18,6),
 cumulative_invoiced_quantity NUMERIC(18,6),
 match_status VARCHAR(24) NOT NULL DEFAULT 'NOT_RECORDED',
 match_note VARCHAR(500),
 CONSTRAINT uq_supplier_invoice_order_line UNIQUE(invoice_id, purchase_order_line_id)
);
CREATE INDEX idx_supplier_invoice_lines_po_line ON supplier_invoice_lines(purchase_order_line_id);
