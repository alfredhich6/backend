CREATE TABLE cafe_profile (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    display_name VARCHAR(100) NOT NULL,
    tagline VARCHAR(180) NOT NULL,
    contact_email VARCHAR(254),
    contact_phone VARCHAR(40),
    address VARCHAR(300),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO cafe_profile (id, display_name, tagline)
VALUES (1, 'AI Café', 'Good food. Good company.');
