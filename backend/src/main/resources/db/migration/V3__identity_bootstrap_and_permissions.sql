CREATE TABLE identity_bootstrap (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    completed_at TIMESTAMPTZ
);

INSERT INTO identity_bootstrap (id) VALUES (1);

INSERT INTO roles (id, code)
VALUES ('5bc198a3-c5bb-4a68-a76e-0c9260940ae4', 'SUPER_ADMIN'),
       ('2e135dbc-a76e-4f34-a4ef-668d5ec2385f', 'USER_MANAGEMENT_ADMIN');

INSERT INTO permissions (id, code)
VALUES ('268828f5-1214-47cb-aa51-235179b2af73', 'user.invite');

INSERT INTO role_permissions (role_id, permission_id)
SELECT id, '268828f5-1214-47cb-aa51-235179b2af73'
FROM roles
WHERE code IN ('SUPER_ADMIN', 'USER_MANAGEMENT_ADMIN');
