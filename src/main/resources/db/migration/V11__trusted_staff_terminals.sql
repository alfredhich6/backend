CREATE TABLE trusted_terminals (
    id UUID PRIMARY KEY,
    label VARCHAR(80) NOT NULL,
    assigned_staff_user_id UUID NOT NULL REFERENCES staff_users(id),
    authorized_by_user_id UUID NOT NULL REFERENCES staff_users(id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX idx_trusted_terminals_assigned_user ON trusted_terminals(assigned_staff_user_id);
CREATE INDEX idx_trusted_terminals_expiry ON trusted_terminals(expires_at);
