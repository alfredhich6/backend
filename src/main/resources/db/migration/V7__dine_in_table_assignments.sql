ALTER TABLE cafe_orders
    ADD COLUMN table_id UUID REFERENCES cafe_tables(id) ON DELETE SET NULL;

CREATE INDEX idx_cafe_orders_table_status
    ON cafe_orders (table_id, status)
    WHERE table_id IS NOT NULL;
