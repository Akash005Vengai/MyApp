package com.lifeos.audit.application;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class AuditLog {
    private final JdbcClient database;

    public AuditLog(JdbcClient database) {
        this.database = database;
    }

    public void success(UUID actor, UUID workspace, String action, String type, UUID resource, String requestId) {
        database.sql("""
                INSERT INTO lifeos.audit_events
                    (id, actor_id, workspace_id, action, resource_type, resource_id, request_id, outcome)
                VALUES (:id, :actor, :workspace, :action, :type, :resource, :request, 'SUCCEEDED')
                """)
                .param("id", UUID.randomUUID()).param("actor", actor).param("workspace", workspace)
                .param("action", action).param("type", type).param("resource", resource)
                .param("request", requestId).update();
    }
}
