CREATE TABLE purchase_order_receipts (
 id UUID PRIMARY KEY,
 purchase_order_id UUID NOT NULL REFERENCES purchase_orders(id) ON DELETE RESTRICT,
 request_key VARCHAR(100) NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 received_at TIMESTAMP WITH TIME ZONE NOT NULL,
 reference VARCHAR(120),
 notes VARCHAR(1000),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_by VARCHAR(32) NOT NULL
);
CREATE INDEX idx_po_receipts_order ON purchase_order_receipts(purchase_order_id, received_at DESC);
CREATE TABLE purchase_order_receipt_lines (
 id UUID PRIMARY KEY,
 receipt_id UUID NOT NULL REFERENCES purchase_order_receipts(id) ON DELETE CASCADE,
 purchase_order_line_id UUID NOT NULL REFERENCES purchase_order_lines(id) ON DELETE RESTRICT,
 received_quantity NUMERIC(18,6) NOT NULL CHECK(received_quantity > 0),
 CONSTRAINT uq_po_receipt_line UNIQUE(receipt_id, purchase_order_line_id)
);
CREATE INDEX idx_po_receipt_lines_order_line ON purchase_order_receipt_lines(purchase_order_line_id);
