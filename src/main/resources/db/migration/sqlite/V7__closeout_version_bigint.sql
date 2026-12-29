-- SQLite reports INTEGER and BIGINT as different JDBC types during Hibernate schema validation.
-- Rebuild the table with the BIGINT declaration expected by the entity's @Version Long.
-- Preserve every existing closeout row and its optimistic-lock version.
CREATE TABLE daily_sales_closeouts_new (
    id BLOB NOT NULL PRIMARY KEY,
    business_date DATE NOT NULL,
    time_zone VARCHAR(64) NOT NULL,
    opening_cash NUMERIC(12,2) NOT NULL CHECK (opening_cash >= 0),
    status VARCHAR(16) NOT NULL CHECK (status IN ('OPEN', 'CLOSED')),
    opened_at TIMESTAMP NOT NULL,
    opened_by VARCHAR(32) NOT NULL,
    closed_at TIMESTAMP,
    closed_by VARCHAR(32),
    completed_order_count INTEGER,
    paid_order_count INTEGER,
    unpaid_order_count INTEGER,
    gross_sales NUMERIC(12,2),
    cash_collected NUMERIC(12,2),
    card_collected NUMERIC(12,2),
    other_collected NUMERIC(12,2),
    unpaid_balance NUMERIC(12,2),
    counted_cash NUMERIC(12,2),
    expected_cash NUMERIC(12,2),
    cash_variance NUMERIC(12,2),
    external_card_batch_total NUMERIC(12,2),
    card_variance NUMERIC(12,2),
    variance_reason VARCHAR(500),
    notes VARCHAR(1000),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_daily_closeout_business_day UNIQUE (business_date, time_zone)
);

INSERT INTO daily_sales_closeouts_new (
    id, business_date, time_zone, opening_cash, status, opened_at, opened_by,
    closed_at, closed_by, completed_order_count, paid_order_count, unpaid_order_count,
    gross_sales, cash_collected, card_collected, other_collected, unpaid_balance,
    counted_cash, expected_cash, cash_variance, external_card_batch_total, card_variance,
    variance_reason, notes, version
)
SELECT
    id, business_date, time_zone, opening_cash, status, opened_at, opened_by,
    closed_at, closed_by, completed_order_count, paid_order_count, unpaid_order_count,
    gross_sales, cash_collected, card_collected, other_collected, unpaid_balance,
    counted_cash, expected_cash, cash_variance, external_card_batch_total, card_variance,
    variance_reason, notes, version
FROM daily_sales_closeouts;

DROP TABLE daily_sales_closeouts;
ALTER TABLE daily_sales_closeouts_new RENAME TO daily_sales_closeouts;
CREATE INDEX idx_daily_closeouts_opened_at ON daily_sales_closeouts(opened_at DESC);
