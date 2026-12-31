ALTER TABLE ledger_source_postings DROP CONSTRAINT ledger_source_postings_source_type_check;
ALTER TABLE ledger_source_postings ADD CONSTRAINT ledger_source_postings_source_type_check
    CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND','ORDER_COGS','INVENTORY_EVENT'));

ALTER TABLE ledger_source_postings DROP CONSTRAINT ledger_source_postings_event_type_check;
ALTER TABLE ledger_source_postings ADD CONSTRAINT ledger_source_postings_event_type_check
    CHECK (event_type IN ('COMPLETION','REFUND','INVENTORY_COGS','INVENTORY_VALUATION'));

CREATE INDEX idx_inventory_valuation_source_event ON inventory_valuation_events(reference, event_type, recorded_at);
