CREATE TABLE IF NOT EXISTS password_setup_codes (
    user_id UUID PRIMARY KEY REFERENCES users(id),
    code_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    sent_at TIMESTAMP
);
