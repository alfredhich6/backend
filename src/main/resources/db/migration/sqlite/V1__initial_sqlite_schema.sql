PRAGMA foreign_keys = ON;

CREATE TABLE menu_categories (
    id BLOB NOT NULL PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT 1
);
CREATE UNIQUE INDEX uq_menu_categories_name_ci ON menu_categories (LOWER(name));

CREATE TABLE menu_items (
    id BLOB NOT NULL PRIMARY KEY,
    category_id BLOB NOT NULL REFERENCES menu_categories(id),
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    price NUMERIC(10,2) NOT NULL CHECK (price >= 0),
    available BOOLEAN NOT NULL DEFAULT 1
);
CREATE INDEX idx_menu_items_category ON menu_items(category_id);

CREATE TABLE cafe_orders (
    id BLOB NOT NULL PRIMARY KEY,
    public_id BLOB NOT NULL UNIQUE,
    status VARCHAR(40) NOT NULL CHECK (status IN ('RECEIVED', 'ACCEPTED', 'PREPARING', 'READY', 'COMPLETED', 'CANCELLED')),
    order_type VARCHAR(40) NOT NULL,
    customer_name VARCHAR(100),
    total NUMERIC(10,2) NOT NULL CHECK (total >= 0),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    table_id BLOB REFERENCES cafe_tables(id) ON DELETE SET NULL
);
CREATE INDEX idx_cafe_orders_created_at ON cafe_orders(created_at DESC);
CREATE INDEX idx_cafe_orders_status_created_at ON cafe_orders(status, created_at ASC);
CREATE INDEX idx_cafe_orders_table_status ON cafe_orders(table_id, status) WHERE table_id IS NOT NULL;

CREATE TABLE cafe_order_items (
    id BLOB NOT NULL PRIMARY KEY,
    order_id BLOB NOT NULL REFERENCES cafe_orders(id) ON DELETE CASCADE,
    menu_item_id BLOB NOT NULL,
    item_name VARCHAR(120) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 50),
    unit_price NUMERIC(10,2) NOT NULL CHECK (unit_price >= 0)
);

CREATE TABLE staff_users (
    id BLOB NOT NULL PRIMARY KEY,
    username VARCHAR(32) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('MANAGER', 'STAFF')),
    active BOOLEAN NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uq_staff_users_username_ci ON staff_users(LOWER(username));

CREATE TABLE cafe_setup_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    manager_setup_completed_at TIMESTAMP NOT NULL
);

CREATE TABLE cafe_tables (
    id BLOB NOT NULL PRIMARY KEY,
    label VARCHAR(40) NOT NULL,
    seats INTEGER NOT NULL CHECK (seats BETWEEN 1 AND 20),
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE', 'OCCUPIED', 'RESERVED')),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uq_cafe_tables_label_ci ON cafe_tables(LOWER(label));

CREATE TABLE cafe_profile (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    display_name VARCHAR(100) NOT NULL,
    tagline VARCHAR(180) NOT NULL,
    contact_email VARCHAR(254),
    contact_phone VARCHAR(40),
    address VARCHAR(300),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO cafe_profile (id, display_name, tagline)
VALUES (1, 'AI Café', 'Good food. Good company.');
