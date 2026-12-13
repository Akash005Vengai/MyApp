package com.lifeos.identity.application;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminBootstrap {
    private final JdbcClient database;
    private final Accounts accounts;

    AdminBootstrap(JdbcClient database, Accounts accounts) {
        this.database = database;
        this.accounts = accounts;
    }

    @Transactional
    public void initialize(String email, String password) {
        int claimed = database.sql("""
                UPDATE lifeos.identity_bootstrap SET completed_at = CURRENT_TIMESTAMP
                WHERE id = 1 AND completed_at IS NULL
                """).update();
        if (claimed == 0) {
            return;
        }

        var account = accounts.create(Accounts.normalizedEmail(email), "Super Admin", accounts.passwordHash(password));
        int assigned = database.sql("""
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, granted_by)
                SELECT :id, :user, id, :user FROM lifeos.roles WHERE code = 'SUPER_ADMIN'
                """)
                .param("id", UUID.randomUUID()).param("user", account.userId()).update();
        if (assigned != 1) {
            throw new IllegalStateException("Super Admin role missing");
        }
        accounts.audit(account.userId(), account.workspaceId(), "identity.bootstrap",
                "user", account.userId(), UUID.randomUUID().toString());
    }
}
