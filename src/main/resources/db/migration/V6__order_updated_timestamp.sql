ALTER TABLE cafe_orders ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
UPDATE cafe_orders SET updated_at = created_at;
