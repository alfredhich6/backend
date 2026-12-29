CREATE TABLE trusted_terminals (
    id BLOB NOT NULL PRIMARY KEY,
    label VARCHAR(80) NOT NULL,
    assigned_staff_user_id BLOB NOT NULL REFERENCES staff_users(id),
    authorized_by_user_id BLOB NOT NULL REFERENCES staff_users(id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP NOT NULL,
    last_used_at TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    revoked_at TIMESTAMP
);
CREATE INDEX idx_trusted_terminals_assigned_user ON trusted_terminals(assigned_staff_user_id);
CREATE INDEX idx_trusted_terminals_expiry ON trusted_terminals(expires_at);
