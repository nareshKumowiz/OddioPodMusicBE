-- Phase 2 onboarding tables: see "OddioPod Phase 2: Secure Device Authentication & Provisioning
-- Architecture (V2)", section 7.3. Written in plain SQL that works on H2 and PostgreSQL.

-- Buyer accounts. Dummy for now: created by POST /api/v1/auth/signup with no password.
CREATE TABLE users (
    id           VARCHAR(36)                 PRIMARY KEY,
    email        VARCHAR(320)                NOT NULL UNIQUE,
    display_name VARCHAR(200),
    created_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

-- Permanent device identities. device_id equals the certificate CN, e.g. esp32-a4cf1289b01c.
CREATE TABLE devices (
    device_id          VARCHAR(64)                 PRIMARY KEY,
    owner_user_id      VARCHAR(36)                 REFERENCES users (id),
    cert_serial_number VARCHAR(64)                 UNIQUE,
    cert_thumbprint    VARCHAR(64),
    status             VARCHAR(16)                 NOT NULL,  -- ACTIVE, REVOKED, UNBOUND
    cert_expires_at    TIMESTAMP(6) WITH TIME ZONE,
    provisioned_at     TIMESTAMP(6) WITH TIME ZONE,
    last_seen_at       TIMESTAMP(6) WITH TIME ZONE
);

CREATE INDEX idx_devices_owner ON devices (owner_user_id);

-- One-time claim tokens. Only the SHA-256 hash is stored; the raw token is never saved.
CREATE TABLE claim_tokens (
    token_hash        VARCHAR(64)                 PRIMARY KEY,
    user_id           VARCHAR(36)                 NOT NULL REFERENCES users (id),
    status            VARCHAR(16)                 NOT NULL,  -- UNUSED, CONSUMED, EXPIRED
    expires_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    used_by_device_id VARCHAR(64)                 REFERENCES devices (device_id),
    created_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    consumed_at       TIMESTAMP(6) WITH TIME ZONE
);

CREATE INDEX idx_claim_tokens_user ON claim_tokens (user_id);
