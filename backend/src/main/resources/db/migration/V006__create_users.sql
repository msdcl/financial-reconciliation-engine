-- Application users. Single-role for now (every authenticated user has full access),
-- but the schema leaves room for a roles column if we ever split read/write/admin.
-- Passwords are stored as BCrypt hashes; the demo user is seeded at boot by UserSeeder
-- so the hash is generated with the runtime's BCrypt version.
CREATE TABLE users (
    user_id       UUID PRIMARY KEY,
    username      VARCHAR(64) NOT NULL UNIQUE,
    display_name  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    enabled       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
