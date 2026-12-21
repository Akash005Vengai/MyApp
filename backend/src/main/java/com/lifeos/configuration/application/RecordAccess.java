package com.lifeos.configuration.application;

import java.util.UUID;

import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
class RecordAccess {
    private final JdbcClient database;

    RecordAccess(JdbcClient database) {
        this.database = database;
    }

    Access read(SessionIdentity identity, UUID workspace) {
        return database.sql("""
                SELECT u.id, w.kind = 'PERSONAL' AS personal,
                       w.kind = 'PERSONAL' OR EXISTS (
                         SELECT 1 FROM lifeos.workspace_permission_grants g
                         WHERE g.workspace_id = w.id AND g.user_id = u.id AND g.permission_code = 'record.write.own'
                       ) AS writable
                FROM lifeos.workspaces w
                JOIN lifeos.workspace_members m ON m.workspace_id = w.id
                JOIN lifeos.users u ON u.id = m.user_id
                WHERE w.id = :workspace AND u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
                  AND ((w.kind = 'PERSONAL' AND w.owner_id = u.id) OR (w.kind = 'SHARED' AND EXISTS (
                    SELECT 1 FROM lifeos.workspace_permission_grants g
                    WHERE g.workspace_id = w.id AND g.user_id = u.id AND g.permission_code = 'record.read'
                  )))
                FOR SHARE OF u, m
                """).param("workspace", workspace).param("email", identity.getUsername())
                .param("version", identity.authVersion())
                .query((row, number) -> new Access(row.getObject("id", UUID.class),
                        row.getBoolean("personal"), row.getBoolean("writable")))
                .optional().orElseThrow(ModuleCatalog.Unavailable::new);
    }

    Access write(SessionIdentity identity, UUID workspace) {
        database.sql("""
                SELECT w.id FROM lifeos.workspaces w WHERE w.id = :workspace AND EXISTS (
                    SELECT 1 FROM lifeos.workspace_members m JOIN lifeos.users u ON u.id = m.user_id
                    WHERE m.workspace_id = w.id AND u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
                ) FOR NO KEY UPDATE OF w
                """).param("workspace", workspace).param("email", identity.getUsername()).param("version", identity.authVersion())
                .query(UUID.class).optional().orElseThrow(ModuleCatalog.Unavailable::new);
        return readWritable(identity, workspace);
    }

    Access readWritable(SessionIdentity identity, UUID workspace) {
        Access access = read(identity, workspace);
        if (!access.writable()) throw new AccessDeniedException("Workspace record writes are unavailable");
        return access;
    }

    record Access(UUID actor, boolean personal, boolean writable) {}
}
