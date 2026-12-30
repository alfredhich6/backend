CREATE TABLE inventory_stock_movements (
    id UUID PRIMARY KEY,
    operation_id UUID NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    ingredient_id UUID NOT NULL REFERENCES ingredients(id),
    location_id UUID NOT NULL REFERENCES inventory_locations(id),
    movement_type VARCHAR(24) NOT NULL CHECK (movement_type IN ('RECEIPT', 'TRANSFER_OUT', 'TRANSFER_IN', 'WASTE', 'COUNT_ADJUSTMENT')),
    quantity_base NUMERIC(18,9) NOT NULL,
    counted_quantity_base NUMERIC(18,9),
    purchase_pack_id UUID REFERENCES ingredient_purchase_packs(id),
    reference VARCHAR(100),
    reason VARCHAR(500),
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_inventory_movement_operation_type UNIQUE (operation_id, movement_type),
    CONSTRAINT ck_stock_movement_count CHECK (
        (movement_type = 'COUNT_ADJUSTMENT' AND counted_quantity_base IS NOT NULL)
        OR (movement_type <> 'COUNT_ADJUSTMENT' AND counted_quantity_base IS NULL)
    )
);
CREATE INDEX idx_stock_movements_ingredient_location ON inventory_stock_movements(ingredient_id, location_id, recorded_at DESC);
CREATE INDEX idx_stock_movements_recorded_at ON inventory_stock_movements(recorded_at DESC);
CREATE INDEX idx_stock_movements_operation ON inventory_stock_movements(operation_id);
