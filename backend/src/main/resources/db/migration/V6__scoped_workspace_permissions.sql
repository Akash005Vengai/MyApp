ALTER TABLE permissions
    ADD COLUMN workspace_scoped BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO permissions (id, code, workspace_scoped)
VALUES ('002f24a3-64bd-4fcb-9d5e-2afcf60feed4', 'workspace.read', TRUE);

INSERT INTO roles (id, code)
VALUES ('f5c79736-0af8-4105-89fc-11b980d8d87d', 'WORKSPACE_VIEWER');

INSERT INTO role_permissions (role_id, permission_id)
VALUES ('f5c79736-0af8-4105-89fc-11b980d8d87d', '002f24a3-64bd-4fcb-9d5e-2afcf60feed4');

CREATE VIEW workspace_permission_grants AS
SELECT w.id AS workspace_id, m.user_id, 'workspace.read'::VARCHAR(100) AS permission_code
FROM workspaces w
JOIN workspace_members m ON m.workspace_id = w.id AND m.user_id = w.owner_id
WHERE w.kind = 'PERSONAL'
UNION ALL
SELECT w.id, m.user_id, p.code
FROM workspaces w
JOIN workspace_members m ON m.workspace_id = w.id
JOIN user_role_assignments ra ON ra.workspace_id = m.workspace_id AND ra.user_id = m.user_id
JOIN role_permissions rp ON rp.role_id = ra.role_id
JOIN permissions p ON p.id = rp.permission_id AND p.workspace_scoped
WHERE w.kind = 'SHARED';
