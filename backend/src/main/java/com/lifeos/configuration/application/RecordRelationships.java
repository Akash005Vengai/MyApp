package com.lifeos.configuration.application;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class RecordRelationships {
    private final JdbcClient database;
    private final ModuleCatalog catalog;
    private final RecordAccess access;
    private final JsonMapper json;
    private final AuditLog audit;

    public RecordRelationships(JdbcClient database, ModuleCatalog catalog, RecordAccess access, JsonMapper json, AuditLog audit) {
        this.database = database;
        this.catalog = catalog;
        this.access = access;
        this.json = json;
        this.audit = audit;
    }

    @Transactional
    public List<GenericRecords.Entry> list(SessionIdentity identity, UUID workspace, String module, UUID source,
                                          String key, UUID after) {
        Scope scope = scope(identity, workspace, module, source, key, false);
        boolean visible = database.sql("""
                SELECT EXISTS (SELECT 1 FROM lifeos.records
                    WHERE id = :source AND workspace_id = :workspace AND (NOT :sourceOwnerOnly OR owner_id = :owner)
                      AND module_id = :sourceModule AND archived_at IS NULL)
                """).param("source", source).param("workspace", workspace).param("owner", scope.owner())
                .param("sourceModule", scope.sourceModule()).param("sourceOwnerOnly", scope.sourceOwnerOnly())
                .query(Boolean.class).single();
        if (!visible) throw new ModuleCatalog.Unavailable();
        return bind("""
                SELECT t.id, t.owner_id, t.schema_version, t.revision, t.data
                FROM lifeos.record_relationships link
                JOIN lifeos.records t ON t.id = link.target_id
                WHERE link.workspace_id = :workspace AND (NOT :personal OR link.owner_id = :owner)
                  AND link.source_id = :source AND link.source_module_id = :sourceModule
                  AND link.target_module_id = :targetModule AND link.relationship_key = :key
                  AND (NOT :targetOwnerOnly OR t.owner_id = :owner)
                  AND t.archived_at IS NULL AND (CAST(:after AS UUID) IS NULL OR t.id > CAST(:after AS UUID))
                ORDER BY t.id LIMIT 20
                """, scope).param("after", after).query((row, number) ->
                        GenericRecords.visibleEntry(row, json, scope.owner(), scope.target().definition())).list();
    }

    @Transactional
    public void link(SessionIdentity identity, UUID workspace, String module, UUID source, String key, UUID target) {
        link(scope(identity, workspace, module, source, key, true), target);
    }

    void initialize(RecordAccess.Access author, UUID workspace, ModuleCatalog.Version module,
                    UUID source, Map<String, List<UUID>> links) {
        Map<String, List<UUID>> requested = links == null ? Map.of() : links;
        var definitions = module.definition().indexedRelationships();
        if (!definitions.keySet().containsAll(requested.keySet())) {
            throw new InvalidDefinition("Record contains unknown relationships");
        }
        int count = 0;
        for (var item : definitions.values()) {
            List<UUID> targets = requested.get(item.key());
            if (targets == null || targets.isEmpty()) {
                if (item.required()) throw new InvalidDefinition("Select a target for relationship " + item.key());
                continue;
            }
            count += targets.size();
            if (count > 80 || targets.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(targets).size() != targets.size()
                    || (item.cardinality().sourceSingle() && targets.size() > 1)) {
                throw new InvalidDefinition("Invalid initial targets for relationship " + item.key());
            }
            var scope = scope(author, workspace, module, source, item);
            for (UUID target : targets) link(scope, target);
        }
    }

    private void link(Scope scope, UUID target) {
        lockRecords(scope, target);
        if (scope.relationship().hierarchical()) ensureAcyclic(scope, target);
        var cardinality = scope.relationship().cardinality();
        int inserted = bind("""
                INSERT INTO lifeos.record_relationships (source_id, source_module_id, target_id, target_module_id,
                    workspace_id, owner_id, relationship_key, source_single, target_single, hierarchical)
                VALUES (:source, :sourceModule, :target, :targetModule, :workspace, :owner, :key, :sourceSingle, :targetSingle, :hierarchical)
                ON CONFLICT DO NOTHING
                """, scope).param("target", target).param("sourceSingle", cardinality.sourceSingle())
                .param("targetSingle", cardinality.targetSingle())
                .param("hierarchical", scope.relationship().hierarchical()).update();
        if (inserted != 0) {
            event(scope, "record.link." + scope.relationship().key());
            return;
        }
        boolean existing = bind("""
                SELECT EXISTS (SELECT 1 FROM lifeos.record_relationships WHERE source_id = :source
                    AND target_id = :target AND relationship_key = :key
                    AND workspace_id = :workspace AND owner_id = :owner
                    AND source_module_id = :sourceModule AND target_module_id = :targetModule)
                """, scope).param("target", target).query(Boolean.class).single();
        if (!existing) throw new ModuleCatalog.Conflict();
    }

    @Transactional
    public void replace(SessionIdentity identity, UUID workspace, String module, UUID source, String key, UUID target) {
        Scope scope = scope(identity, workspace, module, source, key, true);
        if (!scope.relationship().cardinality().sourceSingle()) {
            throw new InvalidDefinition("Replacement is only supported for single-target relationships");
        }
        lockRecords(scope, target);
        bind("""
                DELETE FROM lifeos.record_relationships WHERE source_id = :source AND relationship_key = :key
                  AND workspace_id = :workspace AND owner_id = :owner AND target_id <> :target
                """, scope).param("target", target).update();
        link(scope, target);
    }

    @Transactional
    public void unlink(SessionIdentity identity, UUID workspace, String module, UUID source, String key, UUID target) {
        Scope scope = scope(identity, workspace, module, source, key, true);
        lockRecords(scope, target);
        int removed = bind("""
                DELETE FROM lifeos.record_relationships WHERE source_id = :source AND target_id = :target
                  AND relationship_key = :key AND workspace_id = :workspace AND owner_id = :owner
                  AND source_module_id = :sourceModule AND target_module_id = :targetModule
                """, scope).param("target", target).update();
        if (removed != 0) {
            if (scope.relationship().required() && !bind("""
                    SELECT EXISTS (SELECT 1 FROM lifeos.record_relationships
                        WHERE source_id = :source AND relationship_key = :key AND workspace_id = :workspace)
                    """, scope).query(Boolean.class).single()) {
                throw new InvalidDefinition("A required relationship must retain a target");
            }
            event(scope, "record.unlink." + key);
        }
    }

    int detachForArchive(UUID workspace, UUID id) {
        boolean requiredInbound = database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM lifeos.record_relationships r
                    JOIN lifeos.records src ON src.id = r.source_id
                    JOIN lifeos.modules m ON m.id = r.source_module_id
                    JOIN lifeos.module_versions v ON v.module_id = m.id AND v.version = m.active_version
                    CROSS JOIN LATERAL jsonb_array_elements(COALESCE(v.definition->'relationships', '[]'::jsonb)) AS config(definition)
                    WHERE r.workspace_id = :workspace AND r.target_id = :id AND src.archived_at IS NULL
                      AND config.definition->>'key' = r.relationship_key AND config.definition->>'required' = 'true'
                      AND NOT EXISTS (
                        SELECT 1 FROM lifeos.record_relationships other
                        JOIN lifeos.records remaining ON remaining.id = other.target_id AND remaining.archived_at IS NULL
                        WHERE other.source_id = r.source_id AND other.relationship_key = r.relationship_key
                          AND other.target_id <> :id
                      )
                )
                """).param("workspace", workspace).param("id", id).query(Boolean.class).single();
        if (requiredInbound) throw new InvalidDefinition("Archiving would remove the last target of a required relationship");
        return database.sql("""
                DELETE FROM lifeos.record_relationships
                WHERE workspace_id = :workspace AND (source_id = :id OR target_id = :id)
                """).param("workspace", workspace).param("id", id).update();
    }

    private Scope scope(SessionIdentity identity, UUID workspace, String module, UUID source, String key, boolean write) {
        RecordAccess.Access actor = write ? access.write(identity, workspace) : access.read(identity, workspace);
        catalog.lockCatalog(false);
        var sourceModule = catalog.published(module);
        var relationship = sourceModule.definition().indexedRelationships().get(key);
        if (relationship == null) throw new ModuleCatalog.Unavailable();
        return scope(actor, workspace, sourceModule, source, relationship);
    }

    private Scope scope(RecordAccess.Access actor, UUID workspace, ModuleCatalog.Version module, UUID source,
                        ModuleDefinition.Relationship relationship) {
        return new Scope(workspace, actor.actor(), actor.personal(), actor.personal() || module.definition().ownerOnlyRecords(),
                source, module.id(), catalog.published(relationship.targetModule()), relationship);
    }

    private void ensureAcyclic(Scope scope, UUID target) {
        boolean cycle = bind("""
                WITH RECURSIVE descendants(id) AS (
                    SELECT CAST(:target AS UUID)
                    UNION
                    SELECT r.target_id FROM lifeos.record_relationships r
                    JOIN descendants d ON d.id = r.source_id
                    WHERE r.workspace_id = :workspace AND r.source_module_id = :sourceModule
                      AND r.relationship_key = :key AND r.hierarchical
                )
                SELECT EXISTS (SELECT 1 FROM descendants WHERE id = :source)
                """, scope).param("target", target).query(Boolean.class).single();
        if (cycle) throw new InvalidDefinition("This link would create a parent-child cycle");
    }

    private void lockRecords(Scope scope, UUID target) {
        if (scope.source().equals(target)) throw new InvalidDefinition("A record cannot be linked to itself");
        var locked = bind("""
                SELECT id FROM lifeos.records
                WHERE workspace_id = :workspace AND archived_at IS NULL
                  AND ((id = :source AND module_id = :sourceModule AND owner_id = :owner)
                    OR (id = :target AND module_id = :targetModule AND (NOT :targetOwnerOnly OR owner_id = :owner)))
                ORDER BY id FOR UPDATE
                """, scope).param("target", target).query(UUID.class).list();
        if (locked.size() != 2) throw new ModuleCatalog.Unavailable();
    }

    private JdbcClient.StatementSpec bind(String query, Scope scope) {
        return database.sql(query).param("workspace", scope.workspace()).param("owner", scope.owner())
                .param("source", scope.source()).param("sourceModule", scope.sourceModule())
                .param("targetModule", scope.target().id()).param("key", scope.relationship().key())
                .param("personal", scope.personal()).param("targetOwnerOnly", scope.personal() || scope.target().definition().ownerOnlyRecords());
    }

    private void event(Scope scope, String action) {
        audit.success(scope.owner(), scope.workspace(), action, "record", scope.source(), UUID.randomUUID().toString());
    }

    private record Scope(UUID workspace, UUID owner, boolean personal, boolean sourceOwnerOnly, UUID source,
                         UUID sourceModule, ModuleCatalog.Version target, ModuleDefinition.Relationship relationship) {}
}
