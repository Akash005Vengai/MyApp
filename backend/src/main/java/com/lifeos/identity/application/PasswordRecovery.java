package com.lifeos.identity.application;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordRecovery {
    private final JdbcClient database;
    private final Accounts accounts;
    private final WebSessions sessions;
    private final OneTimeTokens tokens = new OneTimeTokens();

    PasswordRecovery(JdbcClient database, Accounts accounts, WebSessions sessions) {
        this.database = database;
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @Transactional
    public ResetCode issue(String issuerEmail, String targetEmail) {
        String email = Accounts.normalizedEmail(targetEmail);
        UUID issuer = database.sql("""
                SELECT u.id FROM lifeos.users u
                WHERE u.email = :email AND u.status = 'ACTIVE' AND EXISTS (
                    SELECT 1 FROM lifeos.user_role_assignments ra
                    JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                    JOIN lifeos.permissions p ON p.id = rp.permission_id
                    WHERE ra.user_id = u.id AND ra.workspace_id IS NULL AND p.code = 'user.reset_password'
                )
                """).param("email", issuerEmail).query(UUID.class).optional()
                .orElseThrow(() -> new AccessDeniedException("Password recovery permission required"));
        UUID user = database.sql("""
                SELECT id FROM lifeos.users
                WHERE email = :email AND status = 'ACTIVE' FOR UPDATE
                """).param("email", email).query(UUID.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("Account unavailable"));

        UUID resetId = UUID.randomUUID();
        String token = tokens.issue();
        OffsetDateTime expiry = database.sql("""
                INSERT INTO lifeos.password_resets (id, user_id, issued_by, digest, expires_at)
                VALUES (:id, :user, :issuer, :digest, clock_timestamp() + INTERVAL '30 minutes')
                ON CONFLICT (user_id) DO UPDATE
                    SET id = EXCLUDED.id, issued_by = EXCLUDED.issued_by,
                        digest = EXCLUDED.digest, expires_at = EXCLUDED.expires_at
                RETURNING expires_at
                """)
                .param("id", resetId).param("user", user).param("issuer", issuer)
                .param("digest", tokens.digest(token)).query(OffsetDateTime.class).single();

        accounts.audit(issuer, null, "password.reset.issue", "password_reset", resetId, UUID.randomUUID().toString());
        return new ResetCode(token, expiry);
    }

    @Transactional
    public void reset(String token, String password) {
        byte[] digest = tokens.digest(token);
        var user = database.sql("""
                SELECT u.id, u.email FROM lifeos.users u
                JOIN lifeos.password_resets r ON r.user_id = u.id
                WHERE r.digest = :digest AND r.expires_at > clock_timestamp() AND u.status = 'ACTIVE'
                FOR UPDATE OF u
                """)
                .param("digest", digest)
                .query((row, number) -> new ResetUser(row.getObject("id", UUID.class), row.getString("email")))
                .optional().orElseThrow(this::invalidCode);
        UUID resetId = database.sql("""
                DELETE FROM lifeos.password_resets
                WHERE user_id = :user AND digest = :digest AND expires_at > clock_timestamp()
                RETURNING id
                """).param("user", user.id()).param("digest", digest).query(UUID.class).optional()
                .orElseThrow(this::invalidCode);
        accounts.replacePassword(user.id(), password);
        database.sql("UPDATE lifeos.users SET auth_version = auth_version + 1 WHERE id = :user")
                .param("user", user.id()).update();
        sessions.deleteAll(user.email());
        accounts.audit(user.id(), null, "password.reset.complete", "password_reset", resetId,
                UUID.randomUUID().toString());
    }

    private IllegalArgumentException invalidCode() {
        return new IllegalArgumentException("Invalid or expired reset code");
    }

    private record ResetUser(UUID id, String email) {}

    public record ResetCode(String token, OffsetDateTime expiresAt) {}
}
