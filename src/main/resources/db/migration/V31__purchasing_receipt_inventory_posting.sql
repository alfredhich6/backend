ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_posting_status VARCHAR(24) NOT NULL DEFAULT 'NOT_LINKED';
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_posting_note VARCHAR(500);
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_movement_operation_id UUID;
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_posted_quantity_base NUMERIC(18,9);
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_base_currency VARCHAR(3);
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_base_value NUMERIC(24,9);
ALTER TABLE purchase_order_receipt_lines ADD COLUMN inventory_posted_at TIMESTAMP WITH TIME ZONE;
CREATE INDEX idx_po_receipt_lines_inventory_status ON purchase_order_receipt_lines(inventory_posting_status);
