ALTER TABLE cafe_orders
    ADD COLUMN inventory_costing_status VARCHAR(20) NOT NULL DEFAULT 'NOT_ASSESSED';
ALTER TABLE cafe_orders
    ADD COLUMN inventory_cogs_amount NUMERIC(24,9);
ALTER TABLE cafe_orders
    ADD COLUMN inventory_cogs_currency VARCHAR(3);
ALTER TABLE cafe_orders
    ADD COLUMN inventory_costing_note VARCHAR(500);
ALTER TABLE cafe_orders
    ADD COLUMN inventory_costing_retryable BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE inventory_stock_movements_v21 (
    id BLOB NOT NULL PRIMARY KEY,
    operation_id BLOB NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    movement_type VARCHAR(24) NOT NULL CHECK (movement_type IN (
        'RECEIPT', 'TRANSFER_OUT', 'TRANSFER_IN', 'WASTE', 'COUNT_ADJUSTMENT', 'SALE_ISSUE'
    )),
    quantity_base NUMERIC(18,9) NOT NULL,
    counted_quantity_base NUMERIC(18,9),
    purchase_pack_id BLOB,
    reference VARCHAR(100),
    reason VARCHAR(500),
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    purchase_price_id BLOB,
    CONSTRAINT uq_inventory_movement_operation_type UNIQUE (operation_id, movement_type),
    CONSTRAINT fk_stock_movement_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_stock_movement_location FOREIGN KEY (location_id) REFERENCES inventory_locations(id),
    CONSTRAINT fk_stock_movement_purchase_pack FOREIGN KEY (purchase_pack_id) REFERENCES ingredient_purchase_packs(id),
    CONSTRAINT fk_stock_movement_purchase_price FOREIGN KEY (purchase_price_id) REFERENCES ingredient_purchase_prices(id),
    CONSTRAINT ck_stock_movement_count CHECK (
        (movement_type = 'COUNT_ADJUSTMENT' AND counted_quantity_base IS NOT NULL)
        OR (movement_type <> 'COUNT_ADJUSTMENT' AND counted_quantity_base IS NULL)
    )
);

INSERT INTO inventory_stock_movements_v21 (
    id, operation_id, request_fingerprint, ingredient_id, location_id, movement_type,
    quantity_base, counted_quantity_base, purchase_pack_id, reference, reason, recorded_by,
    recorded_at, purchase_price_id
)
SELECT id, operation_id, request_fingerprint, ingredient_id, location_id, movement_type,
    quantity_base, counted_quantity_base, purchase_pack_id, reference, reason, recorded_by,
    recorded_at, purchase_price_id
FROM inventory_stock_movements;

DROP TABLE inventory_stock_movements;
ALTER TABLE inventory_stock_movements_v21 RENAME TO inventory_stock_movements;
CREATE INDEX idx_stock_movements_ingredient_location ON inventory_stock_movements(ingredient_id, location_id, recorded_at DESC);
CREATE INDEX idx_stock_movements_recorded_at ON inventory_stock_movements(recorded_at DESC);
CREATE INDEX idx_stock_movements_operation ON inventory_stock_movements(operation_id);
CREATE INDEX idx_stock_movements_purchase_price ON inventory_stock_movements(purchase_price_id);

CREATE TABLE inventory_valuation_events_v21 (
    id BLOB NOT NULL PRIMARY KEY,
    request_id BLOB NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    event_type VARCHAR(32) NOT NULL CHECK (event_type IN (
        'OPENING_VALUATION', 'RECEIPT_VALUATION', 'WASTE',
        'TRANSFER_OUT', 'TRANSFER_IN', 'COUNT_ADJUSTMENT',
        'BASE_CURRENCY_REVALUATION', 'COUNT_GAIN_VALUATION', 'SALE_ISSUE'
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

INSERT INTO inventory_valuation_events_v21 (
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
ALTER TABLE inventory_valuation_events_v21 RENAME TO inventory_valuation_events;
CREATE INDEX idx_inventory_valuation_events_pair
    ON inventory_valuation_events(ingredient_id, location_id, recorded_at DESC);
