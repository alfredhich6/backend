CREATE TABLE inventory_valuation_events_v18 (
    id BLOB NOT NULL PRIMARY KEY,
    request_id BLOB NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    event_type VARCHAR(32) NOT NULL CHECK (event_type IN (
        'OPENING_VALUATION', 'RECEIPT_VALUATION', 'WASTE',
        'TRANSFER_OUT', 'TRANSFER_IN', 'COUNT_ADJUSTMENT', 'BASE_CURRENCY_REVALUATION'
    )),
    quantity_delta NUMERIC(18,9) NOT NULL,
    value_delta NUMERIC(24,9) NOT NULL,
    resulting_quantity NUMERIC(18,9) NOT NULL CHECK (resulting_quantity >= 0),
    resulting_value NUMERIC(24,9) NOT NULL CHECK (resulting_value >= 0),
    currency VARCHAR(3) NOT NULL,
    reference VARCHAR(100),
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    source_currency VARCHAR(3),
    source_amount NUMERIC(24,9),
    exchange_rate_to_base NUMERIC(24,12),
    exchange_rate_date DATE,
    exchange_rate_source VARCHAR(200),
    base_amount NUMERIC(24,9),
    CONSTRAINT fk_inventory_valuation_event_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_inventory_valuation_event_location FOREIGN KEY (location_id) REFERENCES inventory_locations(id)
);

INSERT INTO inventory_valuation_events_v18 (
    id, request_id, request_fingerprint, ingredient_id, location_id, event_type,
    quantity_delta, value_delta, resulting_quantity, resulting_value, currency,
    reference, reason, recorded_by, recorded_at, source_currency, source_amount,
    exchange_rate_to_base, exchange_rate_date, exchange_rate_source, base_amount
)
SELECT id, request_id, request_fingerprint, ingredient_id, location_id, event_type,
    quantity_delta, value_delta, resulting_quantity, resulting_value, currency,
    reference, reason, recorded_by, recorded_at, source_currency, source_amount,
    exchange_rate_to_base, exchange_rate_date, exchange_rate_source, base_amount
FROM inventory_valuation_events;

DROP TABLE inventory_valuation_events;
ALTER TABLE inventory_valuation_events_v18 RENAME TO inventory_valuation_events;
CREATE INDEX idx_inventory_valuation_events_pair
    ON inventory_valuation_events(ingredient_id, location_id, recorded_at DESC);

CREATE TABLE inventory_currency_change_events (
    id BLOB NOT NULL PRIMARY KEY,
    request_id BLOB NOT NULL UNIQUE,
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
