CREATE TABLE password_resets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE REFERENCES users (id),
    issued_by UUID NOT NULL REFERENCES users (id),
    digest BYTEA NOT NULL UNIQUE CHECK (octet_length(digest) = 32),
    expires_at TIMESTAMPTZ NOT NULL
);

INSERT INTO permissions (id, code)
VALUES ('a0fe3277-e289-49f4-81a8-42de3e6df385', 'user.reset_password');

INSERT INTO role_permissions (role_id, permission_id)
SELECT id, 'a0fe3277-e289-49f4-81a8-42de3e6df385' FROM roles WHERE code = 'SUPER_ADMIN';
