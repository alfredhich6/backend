CREATE TABLE order_adjustments_rebuilt (
    id BLOB NOT NULL PRIMARY KEY,
    order_id BLOB NOT NULL,
    order_item_id BLOB,
    request_id BLOB NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    reversal_of_id BLOB,
    adjustment_type VARCHAR(20) NOT NULL CHECK (adjustment_type IN ('DISCOUNT', 'DISCOUNT_REVERSAL')),
    method VARCHAR(20) NOT NULL CHECK (method IN ('FIXED', 'PERCENTAGE', 'REVERSAL')),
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

INSERT INTO order_adjustments_rebuilt (
    id, order_id, order_item_id, request_id, request_fingerprint, reversal_of_id,
    adjustment_type, method, input_value, applied_amount, amount_before, amount_after,
    reason, recorded_by, recorded_at
)
SELECT
    id, order_id, order_item_id, request_id, request_fingerprint, NULL,
    adjustment_type, method, input_value, applied_amount, amount_before, amount_after,
    reason, recorded_by, recorded_at
FROM order_adjustments;

DROP TABLE order_adjustments;
ALTER TABLE order_adjustments_rebuilt RENAME TO order_adjustments;
CREATE INDEX idx_order_adjustments_order ON order_adjustments(order_id, recorded_at);
CREATE UNIQUE INDEX uq_order_adjustments_request_id ON order_adjustments(request_id);
CREATE UNIQUE INDEX uq_order_adjustments_reversal_of_id ON order_adjustments(reversal_of_id);
