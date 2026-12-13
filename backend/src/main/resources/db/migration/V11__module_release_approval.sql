CREATE TABLE module_version_authors (
    module_id UUID NOT NULL,
    version INTEGER NOT NULL,
    author_id UUID NOT NULL REFERENCES users (id),
    PRIMARY KEY (module_id, version, author_id),
    FOREIGN KEY (module_id, version) REFERENCES module_versions (module_id, version)
);

INSERT INTO module_version_authors (module_id, version, author_id)
SELECT v.module_id, v.version, m.created_by
FROM module_versions v JOIN modules m ON m.id = v.module_id
UNION
SELECT v.module_id, v.version, a.actor_id
FROM module_versions v JOIN audit_events a ON a.resource_id = v.module_id
WHERE a.action IN ('module.draft.create', 'module.draft.update') AND a.actor_id IS NOT NULL;

CREATE TABLE module_releases (
    id UUID PRIMARY KEY,
    module_id UUID NOT NULL REFERENCES modules (id),
    base_version INTEGER,
    target_version INTEGER NOT NULL,
    target_revision BIGINT NOT NULL CHECK (target_revision >= 0),
    definition JSONB NOT NULL CHECK (jsonb_typeof(definition) = 'object'),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('PUBLISH', 'ROLLBACK')),
    state VARCHAR(24) NOT NULL CHECK (state IN ('IN_REVIEW', 'CHANGES_REQUESTED', 'APPROVED', 'PUBLISHED')),
    submitted_by UUID NOT NULL REFERENCES users (id),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_by UUID REFERENCES users (id),
    reviewed_at TIMESTAMPTZ,
    review_comment VARCHAR(1000),
    solo_approval BOOLEAN NOT NULL DEFAULT FALSE,
    applied_by UUID REFERENCES users (id),
    applied_at TIMESTAMPTZ,
    FOREIGN KEY (module_id, base_version) REFERENCES module_versions (module_id, version),
    FOREIGN KEY (module_id, target_version) REFERENCES module_versions (module_id, version)
);

CREATE INDEX module_releases_history_idx ON module_releases (module_id, submitted_at DESC, id);
CREATE INDEX records_module_compatibility_idx ON records (module_id, id);

INSERT INTO permissions (id, code)
VALUES ('10771d91-b6c1-4a2b-af22-385ab6915eb0', 'release.approve');

INSERT INTO roles (id, code) VALUES ('d1fbdd02-fcf3-4731-91dd-33af61a1c4b7', 'RELEASE_ADMIN');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE (r.code = 'RELEASE_ADMIN' AND p.code IN ('release.approve', 'module.publish'))
   OR (r.code = 'SUPER_ADMIN' AND p.code = 'release.approve');
