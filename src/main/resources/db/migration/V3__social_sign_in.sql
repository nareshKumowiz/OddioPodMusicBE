-- Sign-in for the mobile app with Google or Apple.
CREATE TYPE auth_provider AS ENUM ('GOOGLE', 'APPLE');

-- Which provider account belongs to which user. "subject" is the provider's own permanent id for
-- the person (the "sub" claim). It is the key, not the email, because an email can change.
CREATE TABLE user_identities (
    id            UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider      auth_provider NOT NULL,
    subject       VARCHAR(255)  NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    last_login_at TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_user_identities_provider_subject UNIQUE (provider, subject),
    CONSTRAINT uq_user_identities_user_provider    UNIQUE (user_id, provider)
);

-- Refresh tokens, as SHA-256 hashes only. Each one is replaced when it is used. The tokens that
-- follow from one sign-in share a session_id, so that logging out ends all of them.
-- Access tokens are not stored: they are signed and short-lived.
CREATE TABLE refresh_tokens (
    token_hash CHAR(64)    PRIMARY KEY,
    session_id UUID        NOT NULL,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX idx_refresh_tokens_session ON refresh_tokens (session_id);
CREATE INDEX idx_refresh_tokens_user_expires ON refresh_tokens (user_id, expires_at);

-- Not every provider account comes with a verified email address, and only verified ones are saved.
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
