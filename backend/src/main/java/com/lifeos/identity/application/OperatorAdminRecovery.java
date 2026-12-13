package com.lifeos.identity.application;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OperatorAdminRecovery {
    private final JdbcClient database;
    private final Accounts accounts;
    private final WebSessions sessions;

    OperatorAdminRecovery(JdbcClient database, Accounts accounts, WebSessions sessions) {
        this.database = database;
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @Transactional
    public void recover(String email, String password) {
        String normalized = Accounts.normalizedEmail(email);
        database.sql("SELECT id FROM lifeos.identity_bootstrap WHERE id = 1 FOR UPDATE").query(Integer.class).single();
        var admins = database.sql("""
                SELECT u.id, u.email, u.status
                FROM lifeos.users u
                JOIN lifeos.user_role_assignments ra ON ra.user_id = u.id
                JOIN lifeos.roles r ON r.id = ra.role_id
                WHERE ra.workspace_id IS NULL AND r.code = 'SUPER_ADMIN'
                ORDER BY u.id LIMIT 2 FOR UPDATE OF u
                """).query((row, number) -> new Admin(row.getObject("id", UUID.class),
                        row.getString("email"), row.getString("status"))).list();
        if (admins.size() != 1 || !admins.getFirst().email().equals(normalized)
                || "DISABLED".equals(admins.getFirst().status())) {
            throw new IllegalStateException("Recovery requires the sole, non-disabled global Super Admin");
        }

        UUID user = admins.getFirst().id();
        accounts.replacePassword(user, password);
        database.sql("""
                UPDATE lifeos.users SET status = 'ACTIVE', auth_version = auth_version + 1
                WHERE id = :user
                """).param("user", user).update();
        database.sql("DELETE FROM lifeos.password_resets WHERE user_id = :user").param("user", user).update();
        sessions.deleteAll(normalized);
        accounts.audit(null, null, "password.reset.operator", "user", user, UUID.randomUUID().toString());
    }

    private record Admin(UUID id, String email, String status) {}
}
