-- OddioPod Phase 2 schema for PostgreSQL 15+.
--
-- Follows section 6 of "OddioPod Phase 2 Backend PostgreSQL Database Design" (V2.0), limited to
-- what the server implements today: sign-up, claim tokens, provisioning, device certificates and
-- ownership. The design's other tables and columns (user settings and addresses, profile and
-- verification fields, the manufactured_devices allowlist, firmware/volume, figurines and audio)
-- belong in later migrations, together with the code that uses them.

-- 1. ENUM TYPES
CREATE TYPE device_status      AS ENUM ('UNPROVISIONED', 'ACTIVE', 'REVOKED', 'UNBOUND');
CREATE TYPE claim_token_status AS ENUM ('UNUSED', 'CONSUMED', 'EXPIRED');
CREATE TYPE user_device_role   AS ENUM ('OWNER', 'MEMBER');

-- Keeps updated_at current.
CREATE FUNCTION set_updated_at() RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 2. IDENTITY
CREATE TABLE users (
    id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    email        VARCHAR(255) NOT NULL UNIQUE,
    display_name VARCHAR(120),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TRIGGER trg_users_updated_at
    BEFORE UPDATE ON users FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- 3. DEVICES & PKI LIFECYCLE
-- device_id equals the certificate CN. The active_cert_* columns repeat the current row of
-- device_certificates, so the check on every mTLS request reads one row.
CREATE TABLE devices (
    device_id              VARCHAR(32)   PRIMARY KEY CHECK (device_id ~ '^esp32-[0-9a-f]{12}$'),
    status                 device_status NOT NULL DEFAULT 'UNPROVISIONED',
    active_cert_serial     VARCHAR(128)  UNIQUE,
    active_cert_thumbprint CHAR(64),
    active_cert_expires_at TIMESTAMPTZ,
    provisioned_at         TIMESTAMPTZ,
    last_seen_at           TIMESTAMPTZ,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_devices_status ON devices (status);
CREATE INDEX idx_devices_last_seen ON devices (last_seen_at);
CREATE INDEX idx_devices_active_thumbprint
    ON devices (device_id, active_cert_thumbprint) WHERE status = 'ACTIVE';

CREATE TRIGGER trg_devices_updated_at
    BEFORE UPDATE ON devices FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Every certificate ever issued. At most one per device is current.
CREATE TABLE device_certificates (
    id                UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id         VARCHAR(32)  NOT NULL REFERENCES devices (device_id) ON DELETE CASCADE,
    serial_number     VARCHAR(128) NOT NULL UNIQUE,
    thumbprint_sha256 CHAR(64)     NOT NULL UNIQUE,
    issued_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at        TIMESTAMPTZ  NOT NULL,
    revoked_at        TIMESTAMPTZ,
    revocation_reason VARCHAR(128),
    is_current        BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE UNIQUE INDEX uq_device_certificates_current
    ON device_certificates (device_id) WHERE is_current = TRUE;

-- 4. ONBOARDING & OWNERSHIP
CREATE TABLE user_devices (
    id         UUID             PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID             NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_id  VARCHAR(32)      NOT NULL REFERENCES devices (device_id) ON DELETE CASCADE,
    role       user_device_role NOT NULL DEFAULT 'OWNER',
    bound_at   TIMESTAMPTZ      NOT NULL DEFAULT NOW(),
    unbound_at TIMESTAMPTZ
);

-- One active pod per user and one active user per pod. Past bindings (unbound_at set) are kept.
CREATE UNIQUE INDEX uq_user_devices_one_active_per_user
    ON user_devices (user_id) WHERE unbound_at IS NULL;
CREATE UNIQUE INDEX uq_user_devices_one_active_per_device
    ON user_devices (device_id) WHERE unbound_at IS NULL;

-- Only the SHA-256 hash of a token is stored.
-- device_id: in the design this is the pod scanned by the app, NOT NULL and a foreign key to
-- manufactured_devices. That allowlist is not implemented yet, so it is empty until the token is
-- used and then holds the pod that used it.
CREATE TABLE claim_tokens (
    token_hash  CHAR(64)           PRIMARY KEY,
    user_id     UUID               NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_id   VARCHAR(32)        REFERENCES devices (device_id),
    status      claim_token_status NOT NULL DEFAULT 'UNUSED',
    expires_at  TIMESTAMPTZ        NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ        NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_claim_tokens_user_status ON claim_tokens (user_id, status);
CREATE INDEX idx_claim_tokens_expires_at ON claim_tokens (expires_at) WHERE status = 'UNUSED';
