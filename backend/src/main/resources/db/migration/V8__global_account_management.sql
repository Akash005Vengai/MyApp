INSERT INTO permissions (id, code)
VALUES ('122a34b0-a911-4ac5-b8a9-97ea8ace7547', 'user.manage'),
       ('d7aa2265-db90-446e-b71f-8500a5dcbc62', 'role.manage');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE (r.code IN ('SUPER_ADMIN', 'USER_MANAGEMENT_ADMIN') AND p.code = 'user.manage')
   OR (r.code = 'SUPER_ADMIN' AND p.code = 'role.manage');

CREATE INDEX password_resets_issued_by_idx ON password_resets (issued_by);
