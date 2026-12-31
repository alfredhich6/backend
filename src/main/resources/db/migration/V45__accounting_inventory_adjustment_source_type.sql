ALTER TABLE ledger_source_postings DROP CONSTRAINT ledger_source_postings_source_type_check;
ALTER TABLE ledger_source_postings DROP CONSTRAINT ledger_source_postings_event_type_check;
ALTER TABLE ledger_source_postings ADD CONSTRAINT chk_ledger_source_posting_source_type
    CHECK (source_type IN ('ORDER_SALE','ORDER_REFUND','INVENTORY_COGS','INVENTORY_ADJUSTMENT'));
ALTER TABLE ledger_source_postings ADD CONSTRAINT chk_ledger_source_posting_event_type
    CHECK (event_type IN ('COMPLETION','REFUND','SALE_ISSUE','RECEIPT_VALUATION','WASTE','COUNT_ADJUSTMENT','COUNT_GAIN_VALUATION'));
