package com.lifeos.workspace.application;

import java.util.List;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceManagement {
    private static final String VIEWER = "WORKSPACE_VIEWER";
    private static final String MANAGER = "WORKSPACE_MANAGER";

    private final JdbcClient database;
    private final AuditLog audit;

    public WorkspaceManagement(JdbcClient database, AuditLog audit) {
        this.database = database;
        this.audit = audit;
    }

    @Transactional
    public WorkspaceDirectory.Workspace create(String email, long version, String name) {
        if (name == null || name.isBlank() || name.length() > 120 || name.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidWorkspaceName();
        }
        String label = name.strip();
        UUID owner = database.sql("""
                SELECT id FROM lifeos.users
                WHERE email = :email AND auth_version = :version AND status = 'ACTIVE'
                FOR SHARE
                """).param("email", email).param("version", version).query(UUID.class).optional()
                .orElseThrow(WorkspaceUnavailable::new);
        UUID workspace = UUID.randomUUID();
        database.sql("""
                INSERT INTO lifeos.workspaces (id, owner_id, kind, name)
                VALUES (:workspace, :owner, 'SHARED', :name)
                """).param("workspace", workspace).param("owner", owner).param("name", label).update();
        addMembership(workspace, owner);
        grantRole(workspace, owner, owner, workspaceRole(MANAGER));
        record(owner, workspace, "workspace.create", "workspace", workspace);
        return new WorkspaceDirectory.Workspace(workspace, label, "SHARED", true);
    }

    @Transactional
    public List<Member> members(String email, long version, UUID workspace) {
        requireManager(email, version, workspace);
        return database.sql("""
                SELECT u.id, u.display_name, w.owner_id = u.id AS owner,
                       (SELECT r.code FROM lifeos.user_role_assignments ra
                        JOIN lifeos.roles r ON r.id = ra.role_id AND r.workspace_scoped
                        WHERE ra.workspace_id = w.id AND ra.user_id = u.id
                        ORDER BY (r.code = 'WORKSPACE_MANAGER') DESC, r.code LIMIT 1) AS role
                FROM lifeos.workspace_members m
                JOIN lifeos.users u ON u.id = m.user_id
                JOIN lifeos.workspaces w ON w.id = m.workspace_id
                WHERE w.id = :workspace
                ORDER BY owner DESC, u.display_name, u.id
                """).param("workspace", workspace)
                .query((row, number) -> new Member(row.getObject("id", UUID.class),
                        row.getString("display_name"), row.getBoolean("owner"), row.getString("role"))).list();
    }

    @Transactional
    public List<RoleOption> customRoles(String email, long version, UUID workspace) {
        Manager manager = requireManager(email, version, workspace);
        if (!manager.actor().equals(manager.owner())) {
            return List.of();
        }
        return database.sql("""
                SELECT code, custom_name FROM lifeos.roles
                WHERE workspace_scoped AND custom_name IS NOT NULL ORDER BY custom_name, code
                """).query((row, number) -> new RoleOption(row.getString("code"), row.getString("custom_name"))).list();
    }

    @Transactional
    public void setRole(String email, long version, UUID workspace, UUID member, String role) {
        Manager manager = requireManager(email, version, workspace);
        requireDelegation(manager, workspace, member, !VIEWER.equals(role));
        UUID roleId = workspaceRole(role);
        boolean active = database.sql("SELECT EXISTS (SELECT 1 FROM lifeos.users WHERE id = :id AND status = 'ACTIVE')")
                .param("id", member).query(Boolean.class).single();
        if (!active) {
            throw new WorkspaceUnavailable();
        }
        addMembership(workspace, member);
        database.sql("""
                DELETE FROM lifeos.user_role_assignments ra USING lifeos.roles r
                WHERE ra.role_id = r.id AND ra.workspace_id = :workspace AND ra.user_id = :member
                    AND r.workspace_scoped AND r.id <> :role
                """).param("workspace", workspace).param("member", member).param("role", roleId).update();
        grantRole(workspace, member, manager.actor(), roleId);
        record(manager.actor(), workspace, "workspace.member.role." + role, "user", member);
    }

    @Transactional
    public void removeMember(String email, long version, UUID workspace, UUID member) {
        Manager manager = requireManager(email, version, workspace);
        requireDelegation(manager, workspace, member, false);
        database.sql("""
                DELETE FROM lifeos.user_role_assignments WHERE workspace_id = :workspace AND user_id = :member
                """).param("workspace", workspace).param("member", member).update();
        int removed = database.sql("""
                DELETE FROM lifeos.workspace_members WHERE workspace_id = :workspace AND user_id = :member
                """).param("workspace", workspace).param("member", member).update();
        if (removed == 0) {
            throw new WorkspaceUnavailable();
        }
        record(manager.actor(), workspace, "workspace.member.remove", "user", member);
    }

    private Manager requireManager(String email, long version, UUID workspace) {
        UUID owner = database.sql("""
                SELECT owner_id FROM lifeos.workspaces WHERE id = :id AND kind = 'SHARED' FOR UPDATE
                """).param("id", workspace).query(UUID.class).optional().orElseThrow(WorkspaceUnavailable::new);
        UUID actor = database.sql("""
                SELECT u.id FROM lifeos.users u
                WHERE u.email = :email AND u.auth_version = :version AND u.status = 'ACTIVE' AND EXISTS (
                    SELECT 1 FROM lifeos.workspace_permission_grants g
                    WHERE g.user_id = u.id AND g.workspace_id = :workspace
                        AND g.permission_code = 'workspace.members.manage'
                )
                FOR SHARE OF u
                """).param("email", email).param("version", version).param("workspace", workspace)
                .query(UUID.class).optional().orElseThrow(WorkspaceUnavailable::new);
        return new Manager(actor, owner);
    }

    private void requireDelegation(Manager manager, UUID workspace, UUID target, boolean ownerOnlyRole) {
        if (target.equals(manager.owner()) || target.equals(manager.actor())) {
            throw new DelegationDenied();
        }
        if (manager.actor().equals(manager.owner())) {
            return;
        }
        boolean targetManages = database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM lifeos.workspace_permission_grants g
                    WHERE g.workspace_id = :workspace AND g.user_id = :user
                        AND g.permission_code = 'workspace.members.manage'
                )
                """).param("workspace", workspace).param("user", target).query(Boolean.class).single();
        if (ownerOnlyRole || targetManages) {
            throw new DelegationDenied();
        }
    }

    private void addMembership(UUID workspace, UUID member) {
        database.sql("""
                INSERT INTO lifeos.workspace_members (workspace_id, user_id) VALUES (:workspace, :member)
                ON CONFLICT (workspace_id, user_id) DO NOTHING
                """).param("workspace", workspace).param("member", member).update();
    }

    private UUID workspaceRole(String code) {
        return database.sql("SELECT id FROM lifeos.roles WHERE code = :code AND workspace_scoped FOR SHARE")
                .param("code", code).query(UUID.class).optional().orElseThrow(InvalidWorkspaceRole::new);
    }

    private void grantRole(UUID workspace, UUID member, UUID actor, UUID roleId) {
        database.sql("""
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, workspace_id, granted_by)
                VALUES (:id, :member, :role, :workspace, :actor)
                ON CONFLICT (user_id, role_id, workspace_id) DO NOTHING
                """).param("id", UUID.randomUUID()).param("member", member).param("role", roleId)
                .param("workspace", workspace).param("actor", actor).update();
    }

    private void record(UUID actor, UUID workspace, String action, String resourceType, UUID resource) {
        audit.success(actor, workspace, action, resourceType, resource, UUID.randomUUID().toString());
    }

    private record Manager(UUID actor, UUID owner) {}

    public record Member(UUID id, String displayName, boolean owner, String role) {}

    public record RoleOption(String code, String name) {}

    public static class InvalidWorkspaceName extends RuntimeException {}

    public static class InvalidWorkspaceRole extends RuntimeException {}

    public static class WorkspaceUnavailable extends RuntimeException {}

    public static class DelegationDenied extends RuntimeException {}
}
