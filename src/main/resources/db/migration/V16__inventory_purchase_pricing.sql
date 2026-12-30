CREATE TABLE ingredient_purchase_packs (
    id UUID PRIMARY KEY,
    ingredient_id UUID NOT NULL REFERENCES ingredients(id),
    supplier_id UUID NOT NULL REFERENCES suppliers(id),
    pack_label VARCHAR(120) NOT NULL,
    pack_quantity NUMERIC(18,6) NOT NULL CHECK (pack_quantity > 0),
    pack_unit VARCHAR(12) NOT NULL CHECK (pack_unit IN ('G', 'KG', 'ML', 'L', 'EACH')),
    base_quantity NUMERIC(18,9) NOT NULL CHECK (base_quantity > 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_purchase_packs_ingredient ON ingredient_purchase_packs(ingredient_id);
CREATE INDEX idx_purchase_packs_supplier ON ingredient_purchase_packs(supplier_id);

CREATE TABLE ingredient_purchase_prices (
    id UUID PRIMARY KEY,
    purchase_pack_id UUID NOT NULL REFERENCES ingredient_purchase_packs(id),
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    price_per_pack NUMERIC(19,4) NOT NULL CHECK (price_per_pack > 0),
    effective_date DATE NOT NULL,
    invoice_reference VARCHAR(100),
    notes VARCHAR(500),
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_purchase_prices_history ON ingredient_purchase_prices(purchase_pack_id, effective_date DESC, recorded_at DESC);
