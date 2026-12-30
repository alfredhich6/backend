ALTER TABLE inventory_valuation_events
    DROP CONSTRAINT chk_inventory_valuation_event_type;

ALTER TABLE inventory_valuation_events
    ALTER COLUMN event_type TYPE VARCHAR(32);

ALTER TABLE inventory_valuation_events
    ADD CONSTRAINT chk_inventory_valuation_event_type
    CHECK (event_type IN (
        'OPENING_VALUATION',
        'RECEIPT_VALUATION',
        'WASTE',
        'TRANSFER_OUT',
        'TRANSFER_IN',
        'COUNT_ADJUSTMENT',
        'BASE_CURRENCY_REVALUATION'
    ));

CREATE TABLE inventory_currency_change_events (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    from_currency VARCHAR(3) NOT NULL,
    to_currency VARCHAR(3) NOT NULL,
    exchange_rate_to_new_base NUMERIC(24,12) NOT NULL,
    exchange_rate_date DATE NOT NULL,
    exchange_rate_source VARCHAR(200) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    effective_at TIMESTAMP NOT NULL,
    revalued_balance_count INTEGER NOT NULL
);
CREATE INDEX idx_inventory_currency_change_recorded_at
    ON inventory_currency_change_events(recorded_at DESC);
