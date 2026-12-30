ALTER TABLE cafe_order_items
    ADD COLUMN recipe_id BLOB REFERENCES inventory_recipes(id);
CREATE INDEX idx_cafe_order_items_recipe ON cafe_order_items(recipe_id);
