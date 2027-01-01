ALTER TABLE inventory_valuation_events
    DROP CONSTRAINT chk_inventory_valuation_event_type;

ALTER TABLE inventory_valuation_events
    ADD CONSTRAINT chk_inventory_valuation_event_type
    CHECK (event_type IN (
        'OPENING_VALUATION',
        'RECEIPT_VALUATION',
        'WASTE',
        'TRANSFER_OUT',
        'TRANSFER_IN',
        'COUNT_ADJUSTMENT',
        'BASE_CURRENCY_REVALUATION',
        'COUNT_GAIN_VALUATION',
        'SALE_ISSUE',
        'SUPPLIER_INVOICE_TAX_ADJUSTMENT'
    ));
