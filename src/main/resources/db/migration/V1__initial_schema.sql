CREATE TABLE menu_categories (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), name VARCHAR(80) NOT NULL UNIQUE,
 sort_order INTEGER NOT NULL DEFAULT 0, active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE menu_items (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), category_id UUID NOT NULL REFERENCES menu_categories(id),
 name VARCHAR(120) NOT NULL, description VARCHAR(1000), price NUMERIC(10,2) NOT NULL CHECK(price >= 0),
 available BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_menu_items_category ON menu_items(category_id);
CREATE TABLE cafe_orders (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), public_id UUID NOT NULL UNIQUE,
 status VARCHAR(40) NOT NULL, order_type VARCHAR(40) NOT NULL, customer_name VARCHAR(100),
 total NUMERIC(10,2) NOT NULL CHECK(total >= 0), created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_cafe_orders_created_at ON cafe_orders(created_at DESC);
CREATE TABLE cafe_order_items (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), order_id UUID NOT NULL REFERENCES cafe_orders(id) ON DELETE CASCADE,
 menu_item_id UUID NOT NULL, item_name VARCHAR(120) NOT NULL,
 quantity INTEGER NOT NULL CHECK(quantity BETWEEN 1 AND 50), unit_price NUMERIC(10,2) NOT NULL CHECK(unit_price >= 0)
);