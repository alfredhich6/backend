ALTER TABLE inventory_stock_movements
    ADD COLUMN purchase_price_id UUID REFERENCES ingredient_purchase_prices(id);
CREATE INDEX idx_stock_movements_purchase_price ON inventory_stock_movements(purchase_price_id);
