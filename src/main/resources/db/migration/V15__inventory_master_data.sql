CREATE TABLE ingredients (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    base_unit VARCHAR(12) NOT NULL CHECK (base_unit IN ('G', 'KG', 'ML', 'L', 'EACH')),
    notes VARCHAR(500),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE UNIQUE INDEX uq_ingredients_name_ci ON ingredients(LOWER(name));

CREATE TABLE inventory_locations (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE UNIQUE INDEX uq_inventory_locations_name_ci ON inventory_locations(LOWER(name));
