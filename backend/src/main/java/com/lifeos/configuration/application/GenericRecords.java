package com.lifeos.configuration.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class GenericRecords {
    private static final String OWNER_SCOPE = """
            WHERE workspace_id = :workspace AND owner_id = :owner AND module_id = :module
            """;
    private static final String SCOPE = OWNER_SCOPE + " AND archived_at IS NULL";
    private static final String ARCHIVED_SCOPE = OWNER_SCOPE + " AND archived_at IS NOT NULL";
    private static final String READ_SCOPE = """
            WHERE workspace_id = :workspace AND (NOT :personal OR owner_id = :owner) AND module_id = :module
              AND archived_at IS NULL
            """;
    private static final String SEARCH = """
             AND EXISTS (SELECT 1 FROM jsonb_each_text(data) AS field(id, value)
                         WHERE field.id IN (:searchFields) AND strpos(lower(field.value), lower(:search)) > 0)
            """;
    private static final String COLUMNS = "id, owner_id, schema_version, revision, data";

    private final JdbcClient database;
    private final ModuleCatalog catalog;
    private final JsonMapper json;
    private final AuditLog audit;
    private final RecordAccess access;
    private final RecordRelationships relationships;

    public GenericRecords(JdbcClient database, ModuleCatalog catalog, JsonMapper json, AuditLog audit, RecordAccess access,
                          RecordRelationships relationships) {
        this.database = database;
        this.catalog = catalog;
        this.json = json;
        this.audit = audit;
        this.access = access;
        this.relationships = relationships;
    }

    @Transactional
    public List<ModuleCatalog.Version> modules(SessionIdentity identity, UUID workspace) {
        access.read(identity, workspace);
        return catalog.published();
    }

    @Transactional
    public List<Entry> list(SessionIdentity identity, UUID workspace, String key, UUID after, int limit,
                            boolean archived, String search) {
        var actor = archived ? access.readWritable(identity, workspace) : access.read(identity, workspace);
        var module = catalog.published(key);
        List<String> searchFields = search.isEmpty() ? List.of() : module.definition().fields().stream()
                .filter(field -> field.type() == ModuleDefinition.Type.TEXT || field.type() == ModuleDefinition.Type.SINGLE_SELECT)
                .map(ModuleDefinition.Field::id).filter(module.definition().columns()::contains).toList();
        if (!search.isEmpty() && searchFields.isEmpty()) return List.of();
        var query = scope("SELECT " + COLUMNS + " FROM lifeos.records " + (archived ? ARCHIVED_SCOPE : READ_SCOPE)
                + (searchFields.isEmpty() ? "" : SEARCH)
                + " AND (CAST(:after AS UUID) IS NULL OR id > CAST(:after AS UUID)) ORDER BY id LIMIT :limit",
                workspace, actor.actor(), module.id()).param("personal", actor.personal()).param("after", after).param("limit", limit);
        if (!searchFields.isEmpty()) query.param("searchFields", searchFields).param("search", search);
        return query.query(this::entry).list();
    }

    @Transactional
    public Entry get(SessionIdentity identity, UUID workspace, String key, UUID id) {
        var actor = access.read(identity, workspace);
        var module = catalog.published(key);
        return scope("SELECT " + COLUMNS + " FROM lifeos.records " + READ_SCOPE + " AND id = :id",
                workspace, actor.actor(), module.id()).param("personal", actor.personal()).param("id", id).query(this::entry)
                .optional().orElseThrow(ModuleCatalog.Unavailable::new);
    }

    @Transactional
    public Entry create(SessionIdentity identity, UUID workspace, String key, Map<String, Object> data,
                        Map<String, List<UUID>> links) {
        var actor = access.write(identity, workspace);
        UUID owner = actor.actor();
        catalog.lockCatalog(false);
        var module = catalog.published(key);
        module.definition().validateRecord(data);
        var entry = scope("""
                INSERT INTO lifeos.records (id, workspace_id, owner_id, module_id, schema_version, data)
                VALUES (:id, :workspace, :owner, :module, :version, CAST(:data AS JSONB))
                RETURNING %s
                """.formatted(COLUMNS), workspace, owner, module.id())
                .param("id", UUID.randomUUID()).param("version", module.version())
                .param("data", json.writeValueAsString(data)).query(this::entry).single();
        relationships.initialize(actor, workspace, module, entry.id(), links);
        audit(owner, workspace, "record.create", entry.id());
        return entry;
    }

    @Transactional
    public Entry update(SessionIdentity identity, UUID workspace, String key, UUID id, long revision, Map<String, Object> data) {
        UUID owner = access.write(identity, workspace).actor();
        catalog.lockCatalog(false);
        var module = catalog.published(key);
        current(workspace, owner, module.id(), id, revision);
        module.definition().validateRecord(data);
        var entry = scope("""
                UPDATE lifeos.records SET data = CAST(:data AS JSONB), schema_version = :version,
                    revision = revision + 1, updated_at = CURRENT_TIMESTAMP
                """ + SCOPE + " AND id = :id RETURNING " + COLUMNS, workspace, owner, module.id())
                .param("id", id).param("version", module.version()).param("data", json.writeValueAsString(data))
                .query(this::entry).single();
        audit(owner, workspace, "record.update", id);
        return entry;
    }

    @Transactional
    public void archive(SessionIdentity identity, UUID workspace, String key, UUID id, long revision) {
        UUID owner = access.write(identity, workspace).actor();
        catalog.lockCatalog(false);
        var module = catalog.published(key);
        current(workspace, owner, module.id(), id, revision);
        scope("""
                UPDATE lifeos.records SET archived_at = CURRENT_TIMESTAMP,
                    revision = revision + 1, updated_at = CURRENT_TIMESTAMP
                """ + SCOPE + " AND id = :id", workspace, owner, module.id()).param("id", id).update();
        int unlinked = relationships.detachForArchive(workspace, id);
        if (unlinked != 0) audit(owner, workspace, "record.links.detach", id);
        audit(owner, workspace, "record.archive", id);
    }

    @Transactional
    public Entry restore(SessionIdentity identity, UUID workspace, String key, UUID id, long revision,
                         Map<String, List<UUID>> links) {
        var actor = access.write(identity, workspace);
        UUID owner = actor.actor();
        catalog.lockCatalog(false);
        var module = catalog.published(key);
        var archived = scope("SELECT " + COLUMNS + " FROM lifeos.records " + ARCHIVED_SCOPE + " AND id = :id FOR UPDATE",
                workspace, owner, module.id()).param("id", id).query(this::entry)
                .optional().orElseThrow(ModuleCatalog.Unavailable::new);
        if (archived.revision() != revision) throw new ModuleCatalog.Conflict();
        module.definition().validateRecord(json.convertValue(archived.data(), new TypeReference<Map<String, Object>>() {}));
        var restored = scope("""
                UPDATE lifeos.records SET archived_at = NULL, schema_version = :version,
                    revision = revision + 1, updated_at = CURRENT_TIMESTAMP
                """ + ARCHIVED_SCOPE + " AND id = :id RETURNING " + COLUMNS, workspace, owner, module.id())
                .param("id", id).param("version", module.version()).query(this::entry).single();
        relationships.initialize(actor, workspace, module, id, links);
        audit(owner, workspace, "record.restore", id);
        return restored;
    }

    private void current(UUID workspace, UUID owner, UUID module, UUID id, long revision) {
        long actual = scope("SELECT revision FROM lifeos.records " + SCOPE + " AND id = :id FOR UPDATE",
                workspace, owner, module).param("id", id).query(Long.class).optional()
                .orElseThrow(ModuleCatalog.Unavailable::new);
        if (actual != revision) throw new ModuleCatalog.Conflict();
    }

    private JdbcClient.StatementSpec scope(String sql, UUID workspace, UUID owner, UUID module) {
        return database.sql(sql).param("workspace", workspace).param("owner", owner).param("module", module);
    }

    private Entry entry(java.sql.ResultSet row, int number) throws java.sql.SQLException {
        return mapEntry(row, json);
    }

    static Entry mapEntry(java.sql.ResultSet row, JsonMapper json) throws java.sql.SQLException {
        return new Entry(row.getObject("id", UUID.class), row.getObject("owner_id", UUID.class), row.getInt("schema_version"),
                row.getLong("revision"), json.readTree(row.getString("data")));
    }

    private void audit(UUID owner, UUID workspace, String action, UUID id) {
        audit.success(owner, workspace, action, "record", id, UUID.randomUUID().toString());
    }

    public record Entry(UUID id, UUID ownerId, int schemaVersion, long revision, JsonNode data) {}
}
