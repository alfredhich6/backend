CREATE TABLE cafe_tables (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    label VARCHAR(40) NOT NULL,
    seats INTEGER NOT NULL CHECK (seats BETWEEN 1 AND 20),
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (status IN ('AVAILABLE', 'OCCUPIED', 'RESERVED')),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uq_cafe_tables_label_ci ON cafe_tables (LOWER(label));
