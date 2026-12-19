package com.lifeos.identity.application;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class IdentityDirectory implements UserDetailsService {
    static final String GLOBAL_INVITE_GRANT = globalGrant("invitePermission");

    private static String globalGrant(String parameter) {
        return """
            EXISTS (
                SELECT 1
                FROM lifeos.user_role_assignments ra
                JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                JOIN lifeos.permissions p ON p.id = rp.permission_id
                WHERE ra.user_id = u.id AND ra.workspace_id IS NULL AND NOT p.workspace_scoped
                    AND p.code = :%s
            )
            """.formatted(parameter);
    }

    private final JdbcClient database;
    private final ModulePublisher modulePublisher;

    public IdentityDirectory(JdbcClient database, ModulePublisher modulePublisher) {
        this.database = database;
        this.modulePublisher = modulePublisher;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        final String email;
        try {
            email = Accounts.normalizedEmail(username);
        } catch (IllegalArgumentException exception) {
            throw new UsernameNotFoundException("Invalid credentials");
        }
        return database.sql("""
                SELECT u.email, c.password_hash, u.auth_version
                FROM lifeos.users u JOIN lifeos.user_credentials c ON c.user_id = u.id
                WHERE u.email = :email AND u.status = 'ACTIVE'
                """)
                .param("email", email)
                .query((row, number) -> new SessionIdentity(row.getString("email"), row.getString("password_hash"), row.getLong("auth_version")))
                .optional()
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    public boolean isSessionCurrent(SessionIdentity identity) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM lifeos.users
                    WHERE email = :email AND status = 'ACTIVE' AND auth_version = :version
                )
                """)
                .param("email", identity.getUsername()).param("version", identity.authVersion())
                .query(Boolean.class).single();
    }

    public Profile profile(SessionIdentity identity) {
        return database.sql("""
                SELECT u.id, u.display_name, w.id AS workspace_id,
                       %s AS can_invite, %s AS can_manage_users, %s AS can_manage_roles,
                       %s AS can_configure, %s AS can_publish, %s AS can_review_feedback, %s AS can_approve_releases
                FROM lifeos.users u
                JOIN lifeos.workspaces w ON w.owner_id = u.id AND w.kind = 'PERSONAL'
                JOIN lifeos.workspace_members m ON m.workspace_id = w.id AND m.user_id = u.id
                WHERE u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
                """.formatted(GLOBAL_INVITE_GRANT, globalGrant("usersPermission"), globalGrant("rolesPermission"),
                        globalGrant("configurePermission"), globalGrant("publishPermission"), globalGrant("feedbackPermission"),
                        globalGrant("approvePermission")))
                .param("email", identity.getUsername()).param("version", identity.authVersion())
                .param("invitePermission", "user.invite").param("usersPermission", "user.manage")
                .param("rolesPermission", "role.manage").param("configurePermission", "module.configure")
                .param("publishPermission", "module.publish").param("feedbackPermission", "feedback.review").param("approvePermission", "release.approve")
                .query((row, number) -> new Profile(row.getObject("id", UUID.class),
                        row.getString("display_name"), row.getObject("workspace_id", UUID.class),
                        row.getBoolean("can_invite"), row.getBoolean("can_manage_users"), row.getBoolean("can_manage_roles"),
                        row.getBoolean("can_configure"), row.getBoolean("can_publish") && modulePublisher.allows(identity),
                        row.getBoolean("can_review_feedback"),
                        row.getBoolean("can_approve_releases")))
                .optional()
                .orElseThrow(() -> new AccessDeniedException("Account unavailable"));
    }

    public record Profile(UUID id, String displayName, UUID personalWorkspaceId, boolean canInvite,
                          boolean canManageUsers, boolean canManageRoles, boolean canConfigureModules,
                          boolean canPublishModules, boolean canReviewFeedback, boolean canApproveReleases) {}
}
