CREATE TABLE ingredient_purchase_packs (
    id BLOB NOT NULL PRIMARY KEY,
    ingredient_id BLOB NOT NULL,
    supplier_id BLOB NOT NULL,
    pack_label VARCHAR(120) NOT NULL,
    pack_quantity NUMERIC(18,6) NOT NULL CHECK (pack_quantity > 0),
    pack_unit VARCHAR(12) NOT NULL CHECK (pack_unit IN ('G', 'KG', 'ML', 'L', 'EACH')),
    base_quantity NUMERIC(18,6) NOT NULL CHECK (base_quantity > 0),
    active BOOLEAN NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_purchase_pack_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id),
    CONSTRAINT fk_purchase_pack_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers(id)
);
CREATE INDEX idx_purchase_packs_ingredient ON ingredient_purchase_packs(ingredient_id);
CREATE INDEX idx_purchase_packs_supplier ON ingredient_purchase_packs(supplier_id);

CREATE TABLE ingredient_purchase_prices (
    id BLOB NOT NULL PRIMARY KEY,
    purchase_pack_id BLOB NOT NULL,
    currency VARCHAR(3) NOT NULL CHECK (LENGTH(currency) = 3),
    price_per_pack NUMERIC(19,4) NOT NULL CHECK (price_per_pack > 0),
    effective_date DATE NOT NULL,
    invoice_reference VARCHAR(100),
    notes VARCHAR(500),
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_purchase_price_pack FOREIGN KEY (purchase_pack_id) REFERENCES ingredient_purchase_packs(id)
);
CREATE INDEX idx_purchase_prices_history ON ingredient_purchase_prices(purchase_pack_id, effective_date DESC, recorded_at DESC);
