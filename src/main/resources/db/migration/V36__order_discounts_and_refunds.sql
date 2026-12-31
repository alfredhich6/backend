ALTER TABLE cafe_orders ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;
UPDATE cafe_orders SET completed_at = updated_at WHERE status = 'COMPLETED';
ALTER TABLE cafe_orders ADD COLUMN subtotal NUMERIC(10,2) NOT NULL DEFAULT 0;
UPDATE cafe_orders SET subtotal = total;
ALTER TABLE cafe_orders ADD COLUMN discount_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE cafe_orders ADD COLUMN discount_type VARCHAR(20);
ALTER TABLE cafe_orders ADD COLUMN discount_value NUMERIC(12,4);
ALTER TABLE cafe_orders ADD COLUMN discount_reason VARCHAR(500);
ALTER TABLE cafe_orders ADD COLUMN discount_applied_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE cafe_orders ADD COLUMN discount_applied_by VARCHAR(32);
ALTER TABLE cafe_orders ADD COLUMN refunded_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE cafe_orders ADD COLUMN refund_status VARCHAR(20) NOT NULL DEFAULT 'NONE';
CREATE TABLE order_refunds (
 id UUID PRIMARY KEY,
 order_id UUID NOT NULL REFERENCES cafe_orders(id) ON DELETE RESTRICT,
 amount NUMERIC(10,2) NOT NULL CHECK(amount > 0),
 method VARCHAR(20) NOT NULL,
 reason VARCHAR(500) NOT NULL,
 reference VARCHAR(120),
 recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
 recorded_by VARCHAR(32) NOT NULL,
 request_key VARCHAR(64) NOT NULL UNIQUE,
 payload_fingerprint VARCHAR(64) NOT NULL
);
CREATE INDEX idx_order_refunds_order_date ON order_refunds(order_id, recorded_at DESC);
