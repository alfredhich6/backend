CREATE TABLE inventory_recipes (
    id BLOB NOT NULL PRIMARY KEY,
    menu_item_id BLOB NOT NULL,
    version INTEGER NOT NULL CHECK (version > 0),
    yield_quantity NUMERIC(18,9) NOT NULL CHECK (yield_quantity > 0),
    yield_unit VARCHAR(12) NOT NULL DEFAULT 'EACH' CHECK (yield_unit = 'EACH'),
    notes VARCHAR(1000),
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_inventory_recipe_menu_version UNIQUE (menu_item_id, version),
    CONSTRAINT fk_inventory_recipe_menu_item FOREIGN KEY (menu_item_id) REFERENCES menu_items(id)
);
CREATE INDEX idx_inventory_recipes_menu_version ON inventory_recipes(menu_item_id, version DESC);
CREATE TABLE inventory_recipe_lines (
    id BLOB NOT NULL PRIMARY KEY,
    recipe_id BLOB NOT NULL,
    ingredient_id BLOB NOT NULL,
    quantity_base NUMERIC(18,9) NOT NULL CHECK (quantity_base > 0),
    line_order INTEGER NOT NULL CHECK (line_order >= 0),
    CONSTRAINT uq_inventory_recipe_line_ingredient UNIQUE (recipe_id, ingredient_id),
    CONSTRAINT fk_inventory_recipe_line_recipe FOREIGN KEY (recipe_id) REFERENCES inventory_recipes(id),
    CONSTRAINT fk_inventory_recipe_line_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients(id)
);
CREATE INDEX idx_inventory_recipe_lines_recipe ON inventory_recipe_lines(recipe_id, line_order);
CREATE INDEX idx_inventory_recipe_lines_ingredient ON inventory_recipe_lines(ingredient_id);
