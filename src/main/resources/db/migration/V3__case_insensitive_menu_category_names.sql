-- Category names are treated case-insensitively by the Manager API.
-- The initial schema's exact-case UNIQUE constraint is replaced by this index.
ALTER TABLE menu_categories DROP CONSTRAINT IF EXISTS menu_categories_name_key;
CREATE UNIQUE INDEX uq_menu_categories_name_ci ON menu_categories (LOWER(name));
