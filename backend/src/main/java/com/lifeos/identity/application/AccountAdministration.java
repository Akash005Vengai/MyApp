package com.lifeos.identity.application;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountAdministration {
    private final JdbcClient database;
    private final Accounts accounts;
    private final WebSessions sessions;

    AccountAdministration(JdbcClient database, Accounts accounts, WebSessions sessions) {
        this.database = database;
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @Transactional
    public List<AccountSummary> list(SessionIdentity identity, UUID after, int limit) {
        database.sql("SELECT id FROM lifeos.identity_bootstrap WHERE id = 1 FOR SHARE").query(Integer.class).single();
        manager(identity, "user.manage");
        return database.sql("""
                SELECT u.id, u.email, u.display_name, u.status,
                    ARRAY(SELECT r.code FROM lifeos.user_role_assignments ra
                        JOIN lifeos.roles r ON r.id = ra.role_id
                        WHERE ra.user_id = u.id AND ra.workspace_id IS NULL ORDER BY r.code) AS global_roles
                FROM lifeos.users u
                WHERE CAST(:after AS UUID) IS NULL OR u.id > CAST(:after AS UUID)
                ORDER BY u.id LIMIT :limit
                """).param("after", after).param("limit", limit)
                .query((row, number) -> new AccountSummary(row.getObject("id", UUID.class), row.getString("email"),
                        row.getString("display_name"), row.getString("status"),
                        List.of((String[]) row.getArray("global_roles").getArray()))).list();
    }

    @Transactional
    public void setStatus(SessionIdentity identity, UUID id, AccountStatus desired) {
        lockAdministration();
        UUID actor = manager(identity, "user.manage");
        Target target = target(actor, id);
        boolean mayManageRoles = hasPermission(actor, "role.manage");
        if (target.globalRole() && !mayManageRoles) {
            throw new AccessDeniedException("Privileged account");
        }
        if (desired.name().equals(target.status())) {
            return;
        }
        if (desired == AccountStatus.DISABLED && target.superAdmin()) {
            requireAnotherActiveAdmin(id);
        }
        database.sql("UPDATE lifeos.users SET status = :status WHERE id = :id")
                .param("status", desired.name()).param("id", id).update();
        invalidate(id, target.email());
        audit(actor, "user.status." + desired.name(), id);
    }

    @Transactional
    public void setRole(SessionIdentity identity, UUID id, String role, boolean granted) {
        lockAdministration();
        UUID actor = manager(identity, "role.manage");
        UUID roleId = database.sql("""
                SELECT id FROM lifeos.roles WHERE code = :code AND NOT workspace_scoped
                    AND (custom_name IS NOT NULL OR
                        code IN ('SUPER_ADMIN', 'USER_MANAGEMENT_ADMIN', 'RELEASE_ADMIN', 'MODULE_DEVELOPER'))
                """).param("code", role).query(UUID.class).optional()
                .orElseThrow(RoleAdministration.InvalidRole::new);
        Target target = target(actor, id);
        if (granted && !"ACTIVE".equals(target.status())) {
            throw new AccountConflict("Only active accounts can receive global roles");
        }
        if (!granted && "SUPER_ADMIN".equals(role) && target.superAdmin()) {
            requireAnotherActiveAdmin(id);
        }
        int changed = granted ? database.sql("""
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, granted_by)
                VALUES (:id, :user, :role, :actor)
                ON CONFLICT (user_id, role_id, workspace_id) DO NOTHING
                """).param("id", UUID.randomUUID()).param("user", id).param("role", roleId).param("actor", actor).update()
                : database.sql("""
                DELETE FROM lifeos.user_role_assignments
                WHERE user_id = :user AND role_id = :role AND workspace_id IS NULL
                """).param("user", id).param("role", roleId).update();
        if (changed != 0) {
            invalidate(id, target.email());
            audit(actor, "role." + (granted ? "grant." : "revoke.") + role, id);
        }
    }

    // Global role writers, bootstrap and operator recovery share this existing singleton row.
    void lockAdministration() {
        database.sql("SELECT id FROM lifeos.identity_bootstrap WHERE id = 1 FOR UPDATE").query(Integer.class).single();
    }

    UUID manager(SessionIdentity identity, String permission) {
        UUID actor = database.sql("""
                SELECT id FROM lifeos.users
                WHERE email = :email AND auth_version = :version AND status = 'ACTIVE' FOR SHARE
                """)
                .param("email", identity.getUsername()).param("version", identity.authVersion())
                .query(UUID.class).optional().orElseThrow(() -> new AccessDeniedException("Account unavailable"));
        if (!hasPermission(actor, permission)) {
            throw new AccessDeniedException("Global permission required");
        }
        return actor;
    }

    private boolean hasPermission(UUID actor, String permission) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM lifeos.user_role_assignments ra
                    JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                    JOIN lifeos.permissions p ON p.id = rp.permission_id
                    WHERE ra.user_id = :actor AND ra.workspace_id IS NULL
                        AND p.code = :permission AND NOT p.workspace_scoped
                )
                """).param("actor", actor).param("permission", permission).query(Boolean.class).single();
    }

    private Target target(UUID actor, UUID id) {
        if (actor.equals(id)) {
            throw new AccessDeniedException("Self-administration is prohibited");
        }
        return database.sql("""
                SELECT u.email, u.status,
                    EXISTS (SELECT 1 FROM lifeos.user_role_assignments ra
                        WHERE ra.user_id = u.id AND ra.workspace_id IS NULL) AS global_role,
                    EXISTS (SELECT 1 FROM lifeos.user_role_assignments ra
                        JOIN lifeos.roles r ON r.id = ra.role_id
                        WHERE ra.user_id = u.id AND ra.workspace_id IS NULL AND r.code = 'SUPER_ADMIN') AS super_admin
                FROM lifeos.users u WHERE u.id = :id FOR UPDATE OF u
                """).param("id", id)
                .query((row, number) -> new Target(row.getString("email"), row.getString("status"),
                        row.getBoolean("global_role"), row.getBoolean("super_admin")))
                .optional().orElseThrow(AccountUnavailable::new);
    }

    private void requireAnotherActiveAdmin(UUID id) {
        boolean active = database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM lifeos.users u JOIN lifeos.user_role_assignments ra ON ra.user_id = u.id
                    JOIN lifeos.roles r ON r.id = ra.role_id
                    WHERE u.id <> :id AND u.status = 'ACTIVE' AND ra.workspace_id IS NULL AND r.code = 'SUPER_ADMIN'
                )
                """).param("id", id).query(Boolean.class).single();
        if (!active) {
            throw new AccountConflict("An active Super Admin must remain");
        }
    }

    void invalidate(UUID id, String email) {
        database.sql("UPDATE lifeos.users SET auth_version = auth_version + 1 WHERE id = :id").param("id", id).update();
        database.sql("DELETE FROM lifeos.password_resets WHERE user_id = :id OR issued_by = :id").param("id", id).update();
        sessions.deleteAll(email);
    }

    private void audit(UUID actor, String action, UUID id) {
        accounts.audit(actor, null, action, "user", id, UUID.randomUUID().toString());
    }

    public enum AccountStatus { ACTIVE, DISABLED }

    public record AccountSummary(UUID id, String email, String displayName, String status, List<String> globalRoles) {}

    private record Target(String email, String status, boolean globalRole, boolean superAdmin) {}

    public static class AccountUnavailable extends RuntimeException {}

    public static class AccountConflict extends RuntimeException {
        AccountConflict(String message) {
            super(message);
        }
    }
}
