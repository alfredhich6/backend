CREATE TABLE staff_users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username VARCHAR(32) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_staff_users_role CHECK (role IN ('MANAGER', 'STAFF'))
);
CREATE UNIQUE INDEX uq_staff_users_username_ci ON staff_users (LOWER(username));
CREATE UNIQUE INDEX uq_staff_users_single_manager ON staff_users (role) WHERE role = 'MANAGER';
