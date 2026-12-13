CREATE TABLE users (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE CHECK (email = lower(btrim(email)) AND length(email) > 0),
    display_name VARCHAR(120) NOT NULL CHECK (length(btrim(display_name)) > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    auth_version BIGINT NOT NULL DEFAULT 0 CHECK (auth_version >= 0)
);

CREATE TABLE user_credentials (
    user_id UUID PRIMARY KEY REFERENCES users (id),
    password_hash TEXT NOT NULL CHECK (length(password_hash) > 0),
    changed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE user_invitations (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL CHECK (email = lower(btrim(email)) AND length(email) > 0),
    digest BYTEA NOT NULL UNIQUE CHECK (octet_length(digest) = 32),
    issuer_id UUID NOT NULL REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    redeemed_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CHECK (expires_at > created_at),
    CHECK (redeemed_at IS NULL OR (redeemed_at >= created_at AND redeemed_at < expires_at)),
    CHECK (revoked_at IS NULL OR revoked_at >= created_at),
    CHECK (redeemed_at IS NULL OR revoked_at IS NULL)
);

CREATE INDEX user_invitations_expiration_idx ON user_invitations (expires_at);

CREATE TABLE workspaces (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users (id),
    kind VARCHAR(20) NOT NULL CHECK (kind IN ('PERSONAL', 'SHARED')),
    name VARCHAR(120) NOT NULL CHECK (length(btrim(name)) > 0)
);

CREATE UNIQUE INDEX workspaces_personal_owner_uk ON workspaces (owner_id) WHERE kind = 'PERSONAL';

CREATE TABLE workspace_members (
    workspace_id UUID NOT NULL REFERENCES workspaces (id),
    user_id UUID NOT NULL REFERENCES users (id),
    joined_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (workspace_id, user_id)
);

CREATE INDEX workspace_members_user_idx ON workspace_members (user_id, workspace_id);

CREATE TABLE roles (
    id UUID PRIMARY KEY,
    code VARCHAR(60) NOT NULL UNIQUE
);

CREATE TABLE permissions (
    id UUID PRIMARY KEY,
    code VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE role_permissions (
    role_id UUID NOT NULL REFERENCES roles (id),
    permission_id UUID NOT NULL REFERENCES permissions (id),
    PRIMARY KEY (role_id, permission_id)
);

CREATE INDEX role_permissions_permission_idx ON role_permissions (permission_id);

CREATE TABLE user_role_assignments (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id),
    role_id UUID NOT NULL REFERENCES roles (id),
    workspace_id UUID REFERENCES workspaces (id),
    granted_by UUID NOT NULL REFERENCES users (id),
    granted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (workspace_id, user_id) REFERENCES workspace_members (workspace_id, user_id),
    UNIQUE NULLS NOT DISTINCT (user_id, role_id, workspace_id)
);

CREATE INDEX user_role_assignments_workspace_idx ON user_role_assignments (workspace_id, user_id);

CREATE TABLE audit_events (
    id UUID PRIMARY KEY,
    actor_id UUID REFERENCES users (id),
    workspace_id UUID REFERENCES workspaces (id),
    action VARCHAR(80) NOT NULL,
    resource_type VARCHAR(80) NOT NULL,
    resource_id UUID,
    request_id VARCHAR(80) NOT NULL,
    outcome VARCHAR(20) NOT NULL CHECK (outcome IN ('SUCCEEDED', 'DENIED', 'FAILED')),
    summary JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(summary) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX audit_events_timestamp_idx ON audit_events (created_at, id);
CREATE INDEX audit_events_actor_idx ON audit_events (actor_id, created_at, id);
