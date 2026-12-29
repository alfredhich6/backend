-- Preserve the menu category at the time each order line is placed.
-- Existing rows remain NULL and are reported as unattributed historical sales.
ALTER TABLE cafe_order_items ADD COLUMN category_id UUID;
ALTER TABLE cafe_order_items ADD COLUMN category_name VARCHAR(80);
CREATE INDEX idx_cafe_order_items_category_snapshot ON cafe_order_items(category_id);
