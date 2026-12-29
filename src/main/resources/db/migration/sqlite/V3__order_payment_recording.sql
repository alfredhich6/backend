ALTER TABLE cafe_orders
    ADD COLUMN payment_status VARCHAR(20) NOT NULL DEFAULT 'UNPAID'
        CHECK (payment_status IN ('UNPAID', 'PAID'));

ALTER TABLE cafe_orders
    ADD COLUMN payment_method VARCHAR(20)
        CHECK (payment_method IS NULL OR payment_method IN ('CASH', 'CARD', 'OTHER'));

ALTER TABLE cafe_orders
    ADD COLUMN paid_amount NUMERIC(10, 2)
        CHECK (paid_amount IS NULL OR paid_amount >= 0);

ALTER TABLE cafe_orders
    ADD COLUMN paid_at TIMESTAMP;
