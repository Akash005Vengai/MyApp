ALTER TABLE records ADD UNIQUE (id, module_id, workspace_id);

DO $migration$
DECLARE
    constraint_name TEXT;
BEGIN
    SELECT c.conname INTO STRICT constraint_name
    FROM pg_constraint c
    JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
    WHERE c.conrelid = 'record_relationships'::regclass AND c.contype = 'f' AND a.attname = 'target_id';
    EXECUTE format('ALTER TABLE record_relationships DROP CONSTRAINT %I', constraint_name);
END
$migration$;

ALTER TABLE record_relationships
    ADD FOREIGN KEY (target_id, target_module_id, workspace_id) REFERENCES records (id, module_id, workspace_id),
    ADD COLUMN hierarchical BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CHECK (NOT hierarchical OR (source_module_id = target_module_id AND NOT source_single AND target_single));

INSERT INTO permissions (id, code, workspace_scoped)
VALUES ('08adaace-0ae6-49d0-8db0-ad77ebbb2349', 'record.read', TRUE),
       ('97a26f0b-b4e8-4ae1-93ac-e1fc49abdf91', 'record.write.own', TRUE);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE (r.code IN ('WORKSPACE_VIEWER', 'WORKSPACE_MANAGER') AND p.code = 'record.read')
   OR (r.code = 'WORKSPACE_MANAGER' AND p.code = 'record.write.own');

CREATE INDEX records_shared_active_scope_idx ON records (workspace_id, module_id, id)
    WHERE archived_at IS NULL;
