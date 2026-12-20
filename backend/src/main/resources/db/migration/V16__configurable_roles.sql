ALTER TABLE roles
    ADD COLUMN custom_name VARCHAR(120) CHECK (length(btrim(custom_name)) > 0),
    ADD COLUMN workspace_scoped BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0);

UPDATE roles SET workspace_scoped = TRUE
WHERE code IN ('WORKSPACE_VIEWER', 'WORKSPACE_MANAGER');

CREATE INDEX user_role_assignments_role_idx ON user_role_assignments (role_id);
