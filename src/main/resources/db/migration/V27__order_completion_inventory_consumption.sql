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

ALTER TABLE inventory_stock_movements
    DROP CONSTRAINT inventory_stock_movements_movement_type_check;
ALTER TABLE inventory_stock_movements
    ADD CONSTRAINT inventory_stock_movements_movement_type_check
    CHECK (movement_type IN ('RECEIPT', 'TRANSFER_OUT', 'TRANSFER_IN', 'WASTE', 'COUNT_ADJUSTMENT', 'SALE_ISSUE'));

ALTER TABLE inventory_valuation_events
    DROP CONSTRAINT chk_inventory_valuation_event_type;
ALTER TABLE inventory_valuation_events
    ADD CONSTRAINT chk_inventory_valuation_event_type
    CHECK (event_type IN (
        'OPENING_VALUATION', 'RECEIPT_VALUATION', 'WASTE',
        'TRANSFER_OUT', 'TRANSFER_IN', 'COUNT_ADJUSTMENT',
        'BASE_CURRENCY_REVALUATION', 'COUNT_GAIN_VALUATION', 'SALE_ISSUE'
    ));
