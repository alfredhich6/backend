CREATE TABLE cafe_tax_settings (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    configured BOOLEAN NOT NULL DEFAULT FALSE,
    tax_name VARCHAR(80) NOT NULL DEFAULT 'Tax',
    rate NUMERIC(7,4) NOT NULL DEFAULT 0 CHECK (rate >= 0 AND rate <= 100),
    pricing_mode VARCHAR(20) NOT NULL DEFAULT 'EXCLUSIVE' CHECK (pricing_mode IN ('INCLUSIVE', 'EXCLUSIVE')),
    updated_by VARCHAR(100),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO cafe_tax_settings (id, configured, tax_name, rate, pricing_mode)
VALUES (1, FALSE, 'Tax', 0, 'EXCLUSIVE');

ALTER TABLE cafe_orders ADD COLUMN tax_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE cafe_orders ADD COLUMN tax_name VARCHAR(80);
ALTER TABLE cafe_orders ADD COLUMN tax_rate NUMERIC(7,4);
ALTER TABLE cafe_orders ADD COLUMN tax_pricing_mode VARCHAR(20);
ALTER TABLE cafe_orders ADD COLUMN tax_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE cafe_orders ADD COLUMN tip_amount NUMERIC(10,2) NOT NULL DEFAULT 0;

ALTER TABLE order_refunds ADD COLUMN tax_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE order_refunds ADD COLUMN tip_amount NUMERIC(10,2) NOT NULL DEFAULT 0;
