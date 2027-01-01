CREATE TABLE inventory_receipt_cost_components (
    id BLOB NOT NULL PRIMARY KEY,
    component_request_id BLOB NOT NULL UNIQUE,
    receipt_operation_id BLOB NOT NULL,
    valuation_event_request_id BLOB NOT NULL UNIQUE,
    ingredient_id BLOB NOT NULL,
    location_id BLOB NOT NULL,
    component_type VARCHAR(40) NOT NULL CHECK (component_type IN (
        'RECEIPT_BASE_COST',
        'NON_RECOVERABLE_SUPPLIER_TAX'
    )),
    quantity_basis NUMERIC(18,9) NOT NULL CHECK (quantity_basis >= 0),
    base_amount NUMERIC(24,9) NOT NULL CHECK (base_amount >= 0),
    currency VARCHAR(3) NOT NULL,
    reference VARCHAR(100),
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_receipt_cost_component_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_receipt_cost_component_location FOREIGN KEY (location_id) REFERENCES inventory_locations(id),
    CONSTRAINT fk_receipt_cost_component_receipt_event
        FOREIGN KEY (receipt_operation_id) REFERENCES inventory_valuation_events(request_id),
    CONSTRAINT fk_receipt_cost_component_valuation_event
        FOREIGN KEY (valuation_event_request_id) REFERENCES inventory_valuation_events(request_id)
);

CREATE INDEX idx_receipt_cost_component_receipt
    ON inventory_receipt_cost_components(receipt_operation_id, recorded_at);
