CREATE TABLE modules (
    id UUID PRIMARY KEY,
    module_key VARCHAR(60) NOT NULL UNIQUE CHECK (module_key ~ '^[a-z][a-z0-9_]{0,59}$'),
    active_version INTEGER,
    created_by UUID NOT NULL REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE module_versions (
    module_id UUID NOT NULL REFERENCES modules (id),
    version INTEGER NOT NULL CHECK (version > 0),
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    definition JSONB NOT NULL CHECK (jsonb_typeof(definition) = 'object'),
    published_at TIMESTAMPTZ,
    PRIMARY KEY (module_id, version)
);

CREATE UNIQUE INDEX module_versions_open_draft_idx ON module_versions (module_id) WHERE published_at IS NULL;
ALTER TABLE modules ADD FOREIGN KEY (id, active_version) REFERENCES module_versions (module_id, version);

CREATE TABLE records (
    id UUID PRIMARY KEY,
    module_id UUID NOT NULL REFERENCES modules (id),
    workspace_id UUID NOT NULL REFERENCES workspaces (id),
    owner_id UUID NOT NULL REFERENCES users (id),
    schema_version INTEGER NOT NULL,
    data JSONB NOT NULL CHECK (jsonb_typeof(data) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    archived_at TIMESTAMPTZ,
    FOREIGN KEY (module_id, schema_version) REFERENCES module_versions (module_id, version)
);

CREATE INDEX records_active_scope_idx ON records (workspace_id, module_id, owner_id, id)
    WHERE archived_at IS NULL;

INSERT INTO permissions (id, code)
VALUES ('e018739b-53b4-4fad-b03e-3818d4f925fb', 'module.configure'),
       ('db7732dd-3637-4f2d-8e22-7932afb5b60b', 'module.publish');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'SUPER_ADMIN' AND p.code IN ('module.configure', 'module.publish');
