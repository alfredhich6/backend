ALTER TABLE order_adjustments ADD COLUMN request_id BLOB;
ALTER TABLE order_adjustments ADD COLUMN request_fingerprint VARCHAR(64);
UPDATE order_adjustments SET request_id = id, request_fingerprint = printf('%064d', 0);
CREATE UNIQUE INDEX uq_order_adjustments_request_id ON order_adjustments(request_id);
ALTER TABLE order_refunds ADD COLUMN request_id BLOB;
ALTER TABLE order_refunds ADD COLUMN request_fingerprint VARCHAR(64);
UPDATE order_refunds SET request_id = id, request_fingerprint = printf('%064d', 0);
CREATE UNIQUE INDEX uq_order_refunds_request_id ON order_refunds(request_id);
