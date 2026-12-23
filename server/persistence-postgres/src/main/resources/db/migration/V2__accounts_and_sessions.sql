ALTER TABLE users ADD COLUMN username TEXT UNIQUE;
ALTER TABLE users ADD COLUMN password_salt BYTEA;
ALTER TABLE users ADD COLUMN password_hash BYTEA;
ALTER TABLE users ADD CONSTRAINT users_credentials_complete CHECK (
    (username IS NULL AND password_salt IS NULL AND password_hash IS NULL)
    OR (username IS NOT NULL AND password_salt IS NOT NULL AND password_hash IS NOT NULL)
);

CREATE TABLE user_sessions (
    token_hash BYTEA PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_user_sessions_expires_at ON user_sessions(expires_at);
