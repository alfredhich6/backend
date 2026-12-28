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

-- Singleton durable setup marker prevents re-running first setup even if the initial Manager account is later removed; it does not prevent additional Managers being created later by authorized staff administration.
CREATE TABLE cafe_setup_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    manager_setup_completed_at TIMESTAMPTZ NOT NULL
);
