package com.lifeos.identity.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoleAdministration {
    public static final String CUSTOM_CODE_PATTERN = "CUSTOM_[A-Z][A-Z0-9_]{0,40}";
    private static final Set<String> GLOBAL_PERMISSIONS = Set.of(
            "user.invite", "user.manage", "module.configure", "release.approve", "feedback.review");
    private static final Set<String> WORKSPACE_PERMISSIONS = Set.of("workspace.read", "record.read", "record.write.own");

    private static final String DEFINITIONS = """
            SELECT r.id, r.code, r.custom_name, r.workspace_scoped, r.revision,
                ARRAY(SELECT p.code FROM lifeos.role_permissions rp
                    JOIN lifeos.permissions p ON p.id = rp.permission_id
                    WHERE rp.role_id = r.id ORDER BY p.code) AS permissions
            FROM lifeos.roles r WHERE r.custom_name IS NOT NULL
            """;

    private final JdbcClient database;
    private final AccountAdministration accounts;
    private final AuditLog audit;

    RoleAdministration(JdbcClient database, AccountAdministration accounts, AuditLog audit) {
        this.database = database;
        this.accounts = accounts;
        this.audit = audit;
    }

    @Transactional
    public Catalog list(SessionIdentity identity) {
        UUID actor = accounts.manager(identity, "role.manage");
        return new Catalog(definitions(database.sql(DEFINITIONS + " ORDER BY r.code")).list(),
                globalPermissions(actor), WORKSPACE_PERMISSIONS.stream().sorted().toList());
    }

    @Transactional
    public Definition create(SessionIdentity identity, String code, Scope scope, String name, Set<String> permissions) {
        accounts.lockAdministration();
        UUID actor = accounts.manager(identity, "role.manage");
        if (code == null || !code.matches(CUSTOM_CODE_PATTERN)) {
            throw new InvalidRole();
        }
        validate(actor, scope, name, permissions);
        UUID id = UUID.randomUUID();
        int inserted = database.sql("""
                INSERT INTO lifeos.roles (id, code, custom_name, workspace_scoped)
                VALUES (:id, :code, :name, :scoped)
                ON CONFLICT (code) DO NOTHING
                """).param("id", id).param("code", code).param("name", name.strip())
                .param("scoped", scope == Scope.WORKSPACE).update();
        if (inserted == 0) {
            throw new RoleConflict();
        }
        replacePermissions(id, scope, permissions);
        record(actor, "create", id);
        return find(id);
    }

    @Transactional
    public Definition update(SessionIdentity identity, UUID id, long revision, String name, Set<String> permissions) {
        accounts.lockAdministration();
        UUID actor = accounts.manager(identity, "role.manage");
        Definition existing = lock(id, revision);
        validate(actor, existing.scope(), name, permissions);
        boolean grantsChanged = !permissions.equals(Set.copyOf(existing.permissions()));
        if (!grantsChanged && existing.name().equals(name.strip())) {
            return existing;
        }
        if (grantsChanged && assigned(id, actor)) {
            throw new AccessDeniedException("Cannot change permissions on your own role");
        }
        database.sql("UPDATE lifeos.roles SET custom_name = :name, revision = revision + 1 WHERE id = :id")
                .param("name", name.strip()).param("id", id).update();
        if (grantsChanged) {
            replacePermissions(id, existing.scope(), permissions);
            if (existing.scope() == Scope.GLOBAL) {
                invalidateAssignees(id);
            }
        }
        record(actor, "update", id);
        return find(id);
    }

    @Transactional
    public void delete(SessionIdentity identity, UUID id, long revision) {
        accounts.lockAdministration();
        UUID actor = accounts.manager(identity, "role.manage");
        lock(id, revision);
        if (assigned(id, null)) {
            throw new RoleConflict();
        }
        database.sql("DELETE FROM lifeos.role_permissions WHERE role_id = :id").param("id", id).update();
        database.sql("DELETE FROM lifeos.roles WHERE id = :id").param("id", id).update();
        record(actor, "delete", id);
    }

    private List<String> globalPermissions(UUID actor) {
        return database.sql("""
                SELECT DISTINCT p.code FROM lifeos.user_role_assignments ra
                JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                JOIN lifeos.permissions p ON p.id = rp.permission_id
                WHERE ra.user_id = :actor AND ra.workspace_id IS NULL
                    AND NOT p.workspace_scoped AND p.code IN (:allowed)
                ORDER BY p.code
                """).param("actor", actor).param("allowed", GLOBAL_PERMISSIONS).query(String.class).list();
    }

    private void validate(UUID actor, Scope scope, String name, Set<String> permissions) {
        if (scope == null || name == null || name.isBlank() || name.length() > 120
                || name.chars().anyMatch(Character::isISOControl) || permissions == null || permissions.isEmpty()) {
            throw new InvalidRole();
        }
        boolean valid = switch (scope) {
            case GLOBAL -> globalPermissions(actor).containsAll(permissions);
            case WORKSPACE -> WORKSPACE_PERMISSIONS.containsAll(permissions) && permissions.contains("workspace.read")
                    && (!permissions.contains("record.write.own") || permissions.contains("record.read"));
        };
        if (!valid) {
            throw new InvalidRole();
        }
    }

    private Definition lock(UUID id, long revision) {
        Definition existing = definitions(database.sql(DEFINITIONS + " AND r.id = :id FOR UPDATE OF r")
                .param("id", id)).optional().orElseThrow(RoleUnavailable::new);
        if (existing.revision() != revision) {
            throw new RoleConflict();
        }
        return existing;
    }

    private Definition find(UUID id) {
        return definitions(database.sql(DEFINITIONS + " AND r.id = :id").param("id", id)).single();
    }

    private JdbcClient.MappedQuerySpec<Definition> definitions(JdbcClient.StatementSpec statement) {
        return statement.query((row, number) -> new Definition(row.getObject("id", UUID.class),
                row.getString("code"), row.getString("custom_name"),
                row.getBoolean("workspace_scoped") ? Scope.WORKSPACE : Scope.GLOBAL,
                row.getLong("revision"), List.of((String[]) row.getArray("permissions").getArray())));
    }

    private boolean assigned(UUID role, UUID user) {
        return database.sql("""
                SELECT EXISTS (SELECT 1 FROM lifeos.user_role_assignments
                    WHERE role_id = :role AND (CAST(:user AS UUID) IS NULL OR user_id = :user))
                """).param("role", role).param("user", user).query(Boolean.class).single();
    }

    private void replacePermissions(UUID id, Scope scope, Set<String> permissions) {
        database.sql("DELETE FROM lifeos.role_permissions WHERE role_id = :id").param("id", id).update();
        int inserted = database.sql("""
                INSERT INTO lifeos.role_permissions (role_id, permission_id)
                SELECT :role, id FROM lifeos.permissions WHERE workspace_scoped = :scoped AND code IN (:codes)
                """).param("role", id).param("scoped", scope == Scope.WORKSPACE).param("codes", permissions).update();
        if (inserted != permissions.size()) {
            throw new InvalidRole();
        }
    }

    private void invalidateAssignees(UUID id) {
        database.sql("""
                SELECT u.id, u.email FROM lifeos.users u JOIN lifeos.user_role_assignments ra ON ra.user_id = u.id
                WHERE ra.role_id = :id AND ra.workspace_id IS NULL ORDER BY u.id
                """).param("id", id).query((row, number) ->
                new Assignee(row.getObject("id", UUID.class), row.getString("email"))).list()
                .forEach(user -> accounts.invalidate(user.id(), user.email()));
    }

    private void record(UUID actor, String operation, UUID id) {
        audit.success(actor, null, "role.definition." + operation, "role", id, UUID.randomUUID().toString());
    }

    public enum Scope { GLOBAL, WORKSPACE }

    public record Definition(UUID id, String code, String name, Scope scope, long revision, List<String> permissions) {}

    public record Catalog(List<Definition> roles, List<String> globalPermissions, List<String> workspacePermissions) {}

    private record Assignee(UUID id, String email) {}

    public static class InvalidRole extends RuntimeException {}

    public static class RoleUnavailable extends RuntimeException {}

    public static class RoleConflict extends RuntimeException {}
}
