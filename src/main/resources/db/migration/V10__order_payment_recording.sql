ALTER TABLE cafe_orders
    ADD COLUMN payment_status VARCHAR(20) NOT NULL DEFAULT 'UNPAID',
    ADD COLUMN payment_method VARCHAR(20),
    ADD COLUMN paid_amount NUMERIC(10, 2),
    ADD COLUMN paid_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE cafe_orders
    ADD CONSTRAINT chk_cafe_orders_payment_status
        CHECK (payment_status IN ('UNPAID', 'PAID')),
    ADD CONSTRAINT chk_cafe_orders_payment_method
        CHECK (payment_method IS NULL OR payment_method IN ('CASH', 'CARD', 'OTHER')),
    ADD CONSTRAINT chk_cafe_orders_paid_amount
        CHECK (paid_amount IS NULL OR paid_amount >= 0);
