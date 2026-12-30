ALTER TABLE inventory_valuation_events
    DROP CONSTRAINT inventory_valuation_events_event_type_check;

ALTER TABLE inventory_valuation_events
    ADD CONSTRAINT chk_inventory_valuation_event_type
    CHECK (event_type IN ('OPENING_VALUATION', 'RECEIPT_VALUATION'));

ALTER TABLE inventory_valuation_events
    ADD COLUMN source_currency VARCHAR(3),
    ADD COLUMN source_amount NUMERIC(24,9),
    ADD COLUMN exchange_rate_to_base NUMERIC(24,12),
    ADD COLUMN exchange_rate_date DATE,
    ADD COLUMN exchange_rate_source VARCHAR(200),
    ADD COLUMN base_amount NUMERIC(24,9);

UPDATE inventory_valuation_events
SET base_amount = value_delta
WHERE event_type = 'OPENING_VALUATION';