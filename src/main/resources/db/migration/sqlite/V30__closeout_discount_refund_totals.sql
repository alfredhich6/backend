ALTER TABLE daily_sales_closeouts ADD COLUMN comped_order_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE daily_sales_closeouts ADD COLUMN discount_total NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE daily_sales_closeouts ADD COLUMN refund_total NUMERIC(12,2) NOT NULL DEFAULT 0;
