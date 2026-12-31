ALTER TABLE order_adjustments ADD COLUMN reversal_of_id BLOB;
CREATE UNIQUE INDEX uq_order_adjustments_reversal_of_id ON order_adjustments(reversal_of_id);
