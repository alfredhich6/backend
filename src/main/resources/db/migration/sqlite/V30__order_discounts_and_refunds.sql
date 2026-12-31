ALTER TABLE cafe_orders ADD COLUMN subtotal NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE cafe_orders ADD COLUMN discount_total NUMERIC(10,2) NOT NULL DEFAULT 0;
UPDATE cafe_orders SET subtotal = total;
ALTER TABLE cafe_order_items ADD COLUMN discount_total NUMERIC(10,2) NOT NULL DEFAULT 0;

CREATE TABLE order_adjustments (
    id BLOB NOT NULL PRIMARY KEY,
    order_id BLOB NOT NULL,
    order_item_id BLOB,
    adjustment_type VARCHAR(20) NOT NULL CHECK (adjustment_type = 'DISCOUNT'),
    method VARCHAR(20) NOT NULL CHECK (method IN ('FIXED', 'PERCENTAGE')),
    input_value NUMERIC(10,2) NOT NULL CHECK (input_value > 0),
    applied_amount NUMERIC(10,2) NOT NULL CHECK (applied_amount > 0),
    amount_before NUMERIC(10,2) NOT NULL CHECK (amount_before > 0),
    amount_after NUMERIC(10,2) NOT NULL CHECK (amount_after >= 0),
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    FOREIGN KEY (order_id) REFERENCES cafe_orders(id),
    FOREIGN KEY (order_item_id) REFERENCES cafe_order_items(id)
);
CREATE INDEX idx_order_adjustments_order ON order_adjustments(order_id, recorded_at);

CREATE TABLE order_refunds (
    id BLOB NOT NULL PRIMARY KEY,
    order_id BLOB NOT NULL,
    amount NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    method VARCHAR(20) NOT NULL CHECK (method IN ('CASH', 'CARD', 'OTHER')),
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    FOREIGN KEY (order_id) REFERENCES cafe_orders(id)
);
CREATE INDEX idx_order_refunds_order ON order_refunds(order_id, recorded_at);
