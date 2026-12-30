CREATE TABLE inventory_costing_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    costing_method VARCHAR(32) NOT NULL CHECK (costing_method = 'MOVING_WEIGHTED_AVERAGE'),
    base_currency VARCHAR(3) NOT NULL CHECK (length(base_currency) = 3 AND base_currency = upper(base_currency)),
    effective_at TIMESTAMP NOT NULL
);
INSERT INTO inventory_costing_settings (id, costing_method, base_currency, effective_at)
VALUES (1, 'MOVING_WEIGHTED_AVERAGE', 'EUR', CURRENT_TIMESTAMP);

CREATE TABLE inventory_valuation_balances (
    id BLOB NOT NULL PRIMARY KEY,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    quantity_base NUMERIC(18,9) NOT NULL CHECK (quantity_base >= 0),
    inventory_value NUMERIC(24,9) NOT NULL CHECK (inventory_value >= 0),
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status = 'VALUED'),
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_inventory_valuation_pair UNIQUE (ingredient_id, location_id),
    CONSTRAINT fk_inventory_valuation_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_inventory_valuation_location FOREIGN KEY (location_id) REFERENCES inventory_locations(id)
);
CREATE INDEX idx_inventory_valuation_ingredient ON inventory_valuation_balances(ingredient_id);

CREATE TABLE inventory_valuation_events (
    id BLOB NOT NULL PRIMARY KEY,
    request_id BLOB NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    event_type VARCHAR(24) NOT NULL CHECK (event_type = 'OPENING_VALUATION'),
    quantity_delta NUMERIC(18,9) NOT NULL,
    value_delta NUMERIC(24,9) NOT NULL,
    resulting_quantity NUMERIC(18,9) NOT NULL CHECK (resulting_quantity >= 0),
    resulting_value NUMERIC(24,9) NOT NULL CHECK (resulting_value >= 0),
    currency VARCHAR(3) NOT NULL,
    reference VARCHAR(100),
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_inventory_valuation_event_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_inventory_valuation_event_location FOREIGN KEY (location_id) REFERENCES inventory_locations(id)
);
CREATE INDEX idx_inventory_valuation_events_pair ON inventory_valuation_events(ingredient_id, location_id, recorded_at DESC);
