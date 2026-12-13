package com.lifeos.identity.application;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class Accounts {
    private final JdbcClient database;
    private final BCryptPasswordEncoder passwords;

    private final AuditLog auditLog;

    Accounts(JdbcClient database, BCryptPasswordEncoder passwords, AuditLog auditLog) {
        this.database = database;
        this.passwords = passwords;
        this.auditLog = auditLog;
    }

    static String normalizedEmail(String email) {
        if (email == null || email.length() > 254) {
            throw new IllegalArgumentException("Invalid email address");
        }
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[!-?A-~]+@[a-z0-9.-]+") || normalized.length() > 254) {
            throw new IllegalArgumentException("Invalid email address");
        }
        return normalized;
    }

    String passwordHash(String password) {
        if (password == null || password.length() < 12 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must contain at least 12 characters and at most 72 UTF-8 bytes");
        }
        return passwords.encode(password);
    }

    Account create(String email, String displayName, String passwordHash) {
        if (displayName == null || displayName.isBlank() || displayName.length() > 120
                || displayName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid display name");
        }
        UUID userId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        database.sql("""
                INSERT INTO lifeos.users (id, email, display_name, status)
                VALUES (:id, :email, :name, 'ACTIVE')
                """)
                .param("id", userId).param("email", email).param("name", displayName.strip())
                .update();
        database.sql("""
                INSERT INTO lifeos.user_credentials (user_id, password_hash) VALUES (:user, :hash)
                """)
                .param("user", userId).param("hash", passwordHash)
                .update();
        database.sql("""
                INSERT INTO lifeos.workspaces (id, owner_id, kind, name)
                VALUES (:id, :user, 'PERSONAL', 'Personal')
                """)
                .param("id", workspaceId).param("user", userId)
                .update();
        database.sql("""
                INSERT INTO lifeos.workspace_members (workspace_id, user_id) VALUES (:workspace, :user)
                """)
                .param("workspace", workspaceId).param("user", userId)
                .update();
        return new Account(userId, workspaceId);
    }

    void replacePassword(UUID userId, String password) {
        int updated = database.sql("""
                UPDATE lifeos.user_credentials SET password_hash = :hash, changed_at = clock_timestamp()
                WHERE user_id = :user
                """).param("hash", passwordHash(password)).param("user", userId).update();
        if (updated != 1) {
            throw new IllegalStateException("Credentials unavailable");
        }
    }

    void audit(UUID actor, UUID workspace, String action, String type, UUID resource, String requestId) {
        auditLog.success(actor, workspace, action, type, resource, requestId);
    }

    record Account(UUID userId, UUID workspaceId) {}
}
