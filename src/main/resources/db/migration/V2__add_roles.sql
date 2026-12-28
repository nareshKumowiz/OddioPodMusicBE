-- Who may call which API. A role named X here is ROLE_X in SecurityConfig.
--
-- To add a role: insert it in a new migration, add it to security/Roles.java, and add a rule for it
-- in SecurityConfig. A role without a rule gives no access.
--
-- Not to be confused with user_devices.role (OWNER / MEMBER), which is a user's relationship to
-- one pod.
CREATE TABLE roles (
    name        VARCHAR(32)  PRIMARY KEY CHECK (name ~ '^[A-Z][A-Z_]*$'),
    description VARCHAR(255) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

INSERT INTO roles (name, description) VALUES
    ('USER',      'Mobile app user'),
    ('ADMIN',     'Administrator. Not assigned to anyone and not used by any API yet'),
    ('DEVICE',    'Provisioned pod, using its own certificate'),
    ('PROVISION', 'Pod that is not provisioned yet, using the shared claim certificate');

-- Each user and each pod has one role. Existing rows get the default. The name is the key, so
-- reading a role needs no join. PROVISION is never stored on a row: it comes from the claim
-- certificate, before the pod is known.
ALTER TABLE users   ADD COLUMN role VARCHAR(32) NOT NULL DEFAULT 'USER'   REFERENCES roles (name);
ALTER TABLE devices ADD COLUMN role VARCHAR(32) NOT NULL DEFAULT 'DEVICE' REFERENCES roles (name);
