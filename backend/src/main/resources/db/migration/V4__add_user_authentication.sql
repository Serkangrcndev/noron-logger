CREATE TABLE users (
    id UUID PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(16) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_users_role CHECK (role IN ('ADMIN', 'VIEWER'))
);

CREATE INDEX ix_users_enabled_role ON users (enabled, role);

CREATE TABLE auth_setup_state (
    singleton_id SMALLINT PRIMARY KEY CHECK (singleton_id = 1),
    setup_completed BOOLEAN NOT NULL
);

INSERT INTO auth_setup_state (singleton_id, setup_completed) VALUES (1, FALSE);
