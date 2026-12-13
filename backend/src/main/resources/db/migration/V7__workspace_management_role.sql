INSERT INTO permissions (id, code, workspace_scoped)
VALUES ('f21c23e1-a61b-4aa7-ba6b-4cb5d56d8f7c', 'workspace.members.manage', TRUE);

INSERT INTO roles (id, code)
VALUES ('e5a47655-e518-44ab-b40b-218e59464ba6', 'WORKSPACE_MANAGER');

INSERT INTO role_permissions (role_id, permission_id)
SELECT 'e5a47655-e518-44ab-b40b-218e59464ba6', id
FROM permissions
WHERE code IN ('workspace.read', 'workspace.members.manage');
