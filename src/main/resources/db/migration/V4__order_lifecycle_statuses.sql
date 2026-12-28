ALTER TABLE cafe_orders
    ADD CONSTRAINT chk_cafe_orders_status
    CHECK (status IN ('RECEIVED', 'ACCEPTED', 'PREPARING', 'READY', 'COMPLETED', 'CANCELLED'));

CREATE INDEX idx_cafe_orders_status_created_at
    ON cafe_orders(status, created_at ASC);
