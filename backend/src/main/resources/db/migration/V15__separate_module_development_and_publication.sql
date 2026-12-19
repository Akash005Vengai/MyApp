DELETE FROM role_permissions
WHERE permission_id = (SELECT id FROM permissions WHERE code = 'module.publish')
  AND role_id = (SELECT id FROM roles WHERE code = 'RELEASE_ADMIN');

INSERT INTO roles (id, code)
VALUES ('f99aa638-02cb-4a9b-bb2a-6ca20afa38db', 'MODULE_DEVELOPER');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'MODULE_DEVELOPER' AND p.code = 'module.configure';
