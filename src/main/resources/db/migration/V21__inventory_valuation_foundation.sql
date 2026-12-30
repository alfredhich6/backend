CREATE TABLE inventory_costing_settings (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    costing_method VARCHAR(32) NOT NULL CHECK (costing_method = 'MOVING_WEIGHTED_AVERAGE'),
    base_currency VARCHAR(3) NOT NULL CHECK (base_currency ~ '^[A-Z]{3}$'),
    effective_at TIMESTAMP WITH TIME ZONE NOT NULL
);
INSERT INTO inventory_costing_settings (id, costing_method, base_currency, effective_at)
VALUES (1, 'MOVING_WEIGHTED_AVERAGE', 'EUR', CURRENT_TIMESTAMP);

CREATE TABLE inventory_valuation_balances (
    id UUID PRIMARY KEY,
    ingredient_id UUID NOT NULL REFERENCES ingredients(id),
    location_id UUID NOT NULL REFERENCES inventory_locations(id),
    quantity_base NUMERIC(18,9) NOT NULL CHECK (quantity_base >= 0),
    inventory_value NUMERIC(24,9) NOT NULL CHECK (inventory_value >= 0),
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('VALUED')),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_inventory_valuation_pair UNIQUE (ingredient_id, location_id)
);
CREATE INDEX idx_inventory_valuation_ingredient ON inventory_valuation_balances(ingredient_id);

CREATE TABLE inventory_valuation_events (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL UNIQUE,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id UUID NOT NULL REFERENCES ingredients(id),
    location_id UUID NOT NULL REFERENCES inventory_locations(id),
    event_type VARCHAR(24) NOT NULL CHECK (event_type IN ('OPENING_VALUATION')),
    quantity_delta NUMERIC(18,9) NOT NULL,
    value_delta NUMERIC(24,9) NOT NULL,
    resulting_quantity NUMERIC(18,9) NOT NULL CHECK (resulting_quantity >= 0),
    resulting_value NUMERIC(24,9) NOT NULL CHECK (resulting_value >= 0),
    currency VARCHAR(3) NOT NULL,
    reference VARCHAR(100),
    reason VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_inventory_valuation_events_pair ON inventory_valuation_events(ingredient_id, location_id, recorded_at DESC);
