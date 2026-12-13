package com.lifeos.feedback.application;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateFeedback {
    private static final String COLUMNS = "id, title, description, status, revision, created_at";
    private final JdbcClient database;
    private final AuditLog audit;

    public PrivateFeedback(JdbcClient database, AuditLog audit) {
        this.database = database;
        this.audit = audit;
    }

    @Transactional
    public List<Item> list(SessionIdentity identity, boolean review, UUID after, int limit) {
        UUID actor = actor(identity, review);
        String owner = review ? "" : " AND creator_id = :actor";
        var query = database.sql("SELECT " + COLUMNS + " FROM lifeos.feedback_items "
                + "WHERE (CAST(:after AS UUID) IS NULL OR id > CAST(:after AS UUID))"
                + owner + " ORDER BY id LIMIT :limit")
                .param("after", after).param("limit", limit);
        if (!review) query.param("actor", actor);
        return query.query(this::item).list();
    }

    @Transactional
    public Item submit(SessionIdentity identity, String title, String description) {
        UUID actor = actor(identity, false);
        var submitted = database.sql("""
                INSERT INTO lifeos.feedback_items (id, creator_id, title, description)
                VALUES (:id, :creator, :title, :description) RETURNING %s
                """.formatted(COLUMNS)).param("id", UUID.randomUUID()).param("creator", actor)
                .param("title", title.strip()).param("description", description.strip()).query(this::item).single();
        audit.success(actor, null, "feedback.submit", "feedback", submitted.id(), UUID.randomUUID().toString());
        return submitted;
    }

    @Transactional
    public Item update(SessionIdentity identity, UUID id, long revision, Status desired) {
        UUID reviewer = actor(identity, true);
        Status previous = database.sql("SELECT status FROM lifeos.feedback_items WHERE id = :id FOR UPDATE")
                .param("id", id).query((row, number) -> Status.valueOf(row.getString("status"))).optional()
                .orElseThrow(UnknownItem::new);
        if (!previous.canMoveTo(desired)) throw new Conflict();
        var updated = database.sql("""
                UPDATE lifeos.feedback_items SET status = :status, revision = revision + 1
                WHERE id = :id AND revision = :revision RETURNING %s
                """.formatted(COLUMNS)).param("id", id).param("revision", revision)
                .param("status", desired.name()).query(this::item).optional().orElseThrow(Conflict::new);
        audit.success(reviewer, null, "feedback.status." + desired.name(), "feedback", id, UUID.randomUUID().toString());
        return updated;
    }

    private UUID actor(SessionIdentity identity, boolean reviewer) {
        String permission = reviewer ? """
                 AND EXISTS (
                    SELECT 1 FROM lifeos.user_role_assignments ra
                    JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                    JOIN lifeos.permissions p ON p.id = rp.permission_id
                    WHERE ra.user_id = u.id AND ra.workspace_id IS NULL
                      AND p.code = 'feedback.review' AND NOT p.workspace_scoped
                 )
                """ : "";
        return database.sql("""
                SELECT u.id FROM lifeos.users u
                WHERE u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
                """ + permission + " FOR SHARE OF u")
                .param("email", identity.getUsername()).param("version", identity.authVersion())
                .query(UUID.class).optional().orElseThrow(() -> new AccessDeniedException("Feedback access unavailable"));
    }

    private Item item(ResultSet row, int number) throws SQLException {
        return new Item(row.getObject("id", UUID.class), row.getString("title"), row.getString("description"),
                Status.valueOf(row.getString("status")), row.getLong("revision"),
                row.getObject("created_at", OffsetDateTime.class));
    }

    public enum Status {
        SUBMITTED, UNDER_REVIEW, ACCEPTED, REJECTED;

        boolean canMoveTo(Status desired) {
            return (this == SUBMITTED && desired == UNDER_REVIEW)
                    || (this == UNDER_REVIEW && (desired == ACCEPTED || desired == REJECTED));
        }
    }

    public record Item(UUID id, String title, String description, Status status, long revision, OffsetDateTime createdAt) {}

    public static final class Conflict extends RuntimeException {}
    public static final class UnknownItem extends RuntimeException {}
}
