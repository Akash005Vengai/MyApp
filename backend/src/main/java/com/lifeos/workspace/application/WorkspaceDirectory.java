package com.lifeos.workspace.application;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class WorkspaceDirectory {
    private static final String READABLE_WORKSPACES = """
            SELECT w.id, w.name, w.kind, w.kind = 'PERSONAL' OR EXISTS (
                SELECT 1 FROM lifeos.workspace_permission_grants g
                JOIN lifeos.users u ON u.id = g.user_id
                WHERE g.workspace_id = w.id AND g.permission_code = 'record.write.own'
                  AND u.email = :email AND u.auth_version = :version AND u.status = 'ACTIVE'
            ) AS can_write_records
            FROM lifeos.workspaces w
            WHERE EXISTS (
                SELECT 1 FROM lifeos.workspace_permission_grants g
                JOIN lifeos.users u ON u.id = g.user_id
                WHERE g.workspace_id = w.id AND g.permission_code = 'workspace.read'
                  AND u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version
            )
            """;

    private final JdbcClient database;

    public WorkspaceDirectory(JdbcClient database) {
        this.database = database;
    }

    public List<Workspace> list(String email, long authVersion) {
        return database.sql(READABLE_WORKSPACES + " ORDER BY w.kind, w.name, w.id")
                .param("email", email).param("version", authVersion)
                .query(this::mapWorkspace).list();
    }

    public Optional<Workspace> find(String email, long authVersion, UUID id) {
        return database.sql(READABLE_WORKSPACES + " AND w.id = :id")
                .param("email", email).param("version", authVersion).param("id", id)
                .query(this::mapWorkspace).optional();
    }

    private Workspace mapWorkspace(ResultSet row, int number) throws SQLException {
        return new Workspace(row.getObject("id", UUID.class), row.getString("name"), row.getString("kind"), row.getBoolean("can_write_records"));
    }

    public record Workspace(UUID id, String name, String kind, boolean canWriteRecords) {}
}
