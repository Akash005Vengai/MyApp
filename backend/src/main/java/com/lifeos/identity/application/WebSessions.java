package com.lifeos.identity.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WebSessions {
    private final JdbcClient database;
    private final Accounts accounts;

    WebSessions(JdbcClient database, Accounts accounts) {
        this.database = database;
        this.accounts = accounts;
    }

    public List<SessionSummary> list(String email, String currentSessionId) {
        return database.sql("""
                SELECT s.primary_id, s.creation_time, s.last_access_time, s.expiry_time,
                       s.session_id = :current AS is_current
                FROM lifeos.spring_session s
                JOIN lifeos.users u ON u.email = s.principal_name
                WHERE u.email = :email AND u.status = 'ACTIVE' AND s.expiry_time > :now
                ORDER BY is_current DESC, s.last_access_time DESC, s.primary_id
                """)
                .param("current", currentSessionId).param("email", email)
                .param("now", Instant.now().toEpochMilli())
                .query((row, number) -> new SessionSummary(UUID.fromString(row.getString("primary_id")),
                        Instant.ofEpochMilli(row.getLong("creation_time")),
                        Instant.ofEpochMilli(row.getLong("last_access_time")),
                        Instant.ofEpochMilli(row.getLong("expiry_time")), row.getBoolean("is_current")))
                .list();
    }

    @Transactional
    public boolean revoke(String email, String currentSessionId, UUID managementId) {
        var owner = database.sql("""
                DELETE FROM lifeos.spring_session s
                USING lifeos.users u
                WHERE s.primary_id = :id AND s.session_id <> :current
                    AND s.principal_name = u.email AND u.email = :email AND u.status = 'ACTIVE'
                    AND s.expiry_time > :now
                RETURNING u.id
                """)
                .param("id", managementId.toString()).param("current", currentSessionId)
                .param("email", email).param("now", Instant.now().toEpochMilli())
                .query(UUID.class)
                .optional();
        owner.ifPresent(actor -> accounts.audit(actor, null, "session.revoke",
                "user_session", managementId, UUID.randomUUID().toString()));
        return owner.isPresent();
    }

    @Transactional
    public void revokeAll(String email, long expectedVersion) {
        var user = database.sql("""
                UPDATE lifeos.users SET auth_version = auth_version + 1
                WHERE email = :email AND status = 'ACTIVE' AND auth_version = :version
                RETURNING id
                """)
                .param("email", email).param("version", expectedVersion).query(UUID.class).optional()
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Session unavailable"));
        deleteAll(email);
        accounts.audit(user, null, "session.revoke_all", "user", user, UUID.randomUUID().toString());
    }

    void deleteAll(String email) {
        database.sql("DELETE FROM lifeos.spring_session WHERE principal_name = :email")
                .param("email", email).update();
    }

    public record SessionSummary(UUID id, Instant createdAt, Instant lastAccessAt, Instant expiresAt, boolean current) {}
}
