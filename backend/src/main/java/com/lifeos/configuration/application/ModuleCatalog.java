package com.lifeos.configuration.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ModuleCatalog {
    private static final int CONFIGURATION_FORMAT = 1;
    private final JdbcClient database;
    private final JsonMapper json;
    private final AuditLog audit;
    private final ObjectReader configurationReader;

    public ModuleCatalog(JdbcClient database, JsonMapper json, AuditLog audit) {
        this.database = database;
        this.json = json;
        this.audit = audit;
        this.configurationReader = json.rebuild().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build()
                .readerFor(ConfigurationFile.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .with(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
    }

    @Transactional
    public Version draft(SessionIdentity identity, String key, Integer expectedVersion, Long revision, ModuleDefinition definition) {
        UUID actor = administrator(identity, "module.configure");
        validateKey(key);
        if (definition == null) throw new InvalidDefinition("Module definition is required");
        definition.validate();
        lockCatalog(true);
        var found = module(key);
        if (found.isEmpty() && (expectedVersion != null || revision != null)) throw new Conflict();
        var module = found.orElseGet(() -> createModule(key, actor));
        var open = openDraft(module.id());
        if (open.isEmpty()) {
            if (expectedVersion != null || revision != null) throw new Conflict();
            int number = database.sql("""
                    SELECT COALESCE(MAX(version), 0) + 1 FROM lifeos.module_versions WHERE module_id = :module
                    """).param("module", module.id()).query(Integer.class).single();
            database.sql("""
                    INSERT INTO lifeos.module_versions (module_id, version, definition)
                    VALUES (:module, :version, CAST(:definition AS JSONB))
                    """).param("module", module.id()).param("version", number)
                    .param("definition", json.writeValueAsString(definition)).update();
            recordAuthor(module.id(), number, actor);
            audit(actor, module.id(), "module.draft.create");
            return new Version(module.id(), key, number, 0, definition);
        }
        Version draft = open.get();
        if (expectedVersion == null || expectedVersion != draft.version() || revision == null || revision != draft.revision()) throw new Conflict();
        database.sql("""
                UPDATE lifeos.module_versions SET definition = CAST(:definition AS JSONB), revision = revision + 1
                WHERE module_id = :module AND version = :version AND published_at IS NULL
                """).param("module", module.id()).param("version", draft.version())
                .param("definition", json.writeValueAsString(definition)).update();
        recordAuthor(module.id(), draft.version(), actor);
        audit(actor, module.id(), "module.draft.update");
        return new Version(module.id(), key, draft.version(), revision + 1, definition);
    }

    void activate(UUID module, int version, boolean publishDraft) {
        if (publishDraft) {
            int changed = database.sql("""
                    UPDATE lifeos.module_versions SET published_at = CURRENT_TIMESTAMP
                    WHERE module_id = :module AND version = :version AND published_at IS NULL
                    """).param("module", module).param("version", version).update();
            if (changed != 1) throw new Conflict();
        }
        database.sql("UPDATE lifeos.modules SET active_version = :version WHERE id = :module")
                .param("module", module).param("version", version).update();
    }

    void bumpRevision() {
        database.sql("UPDATE lifeos.configuration_catalog SET row_version = row_version + 1 WHERE id = 1").update();
    }

    List<Version> history(UUID module) {
        return queryVersions("""
                WHERE m.id = :module AND d.published_at IS NOT NULL ORDER BY d.version DESC LIMIT 30
                """).param("module", module).query(this::mapVersion).list();
    }

    Version publishedVersion(UUID module, int version) {
        return queryVersions("WHERE m.id = :module AND d.version = :version AND d.published_at IS NOT NULL")
                .param("module", module).param("version", version).query(this::mapVersion).optional()
                .orElseThrow(Unavailable::new);
    }

    private void recordAuthor(UUID module, int version, UUID actor) {
        database.sql("""
                INSERT INTO lifeos.module_version_authors (module_id, version, author_id)
                VALUES (:module, :version, :actor) ON CONFLICT DO NOTHING
                """).param("module", module).param("version", version).param("actor", actor).update();
    }

    @Transactional
    public Version getDraft(SessionIdentity identity, String key) {
        administrator(identity, "module.configure");
        return module(key).flatMap(module -> openDraft(module.id())).orElseThrow(Unavailable::new);
    }

    @Transactional
    public DraftComparison compareDraft(SessionIdentity identity, String key) {
        administrator(identity, "module.configure");
        lockCatalog(false);
        var module = module(key).orElseThrow(Unavailable::new);
        var draft = openDraft(module.id()).orElseThrow(Unavailable::new);
        var published = module.activeVersion() == null ? null : publishedVersion(module.id(), module.activeVersion());
        return new DraftComparison(draft, published);
    }

    @Transactional
    public ConfigurationFile exportConfiguration(SessionIdentity identity, String key) {
        administrator(identity, "module.configure");
        validateKey(key);
        lockCatalog(false);
        var module = module(key).orElseThrow(Unavailable::new);
        var source = openDraft(module.id()).orElseGet(() -> {
            if (module.activeVersion() == null) throw new Unavailable();
            return publishedVersion(module.id(), module.activeVersion());
        });
        return new ConfigurationFile(CONFIGURATION_FORMAT, key, source.definition());
    }

    @Transactional
    public ModuleDefinition prepareImport(SessionIdentity identity, String destination, byte[] document) {
        administrator(identity, "module.configure");
        validateKey(destination);
        ConfigurationFile file;
        try {
            file = configurationReader.readValue(document);
        } catch (JacksonException invalid) {
            throw new InvalidDefinition("Choose a valid LifeOS configuration JSON file");
        }
        if (file == null || file.formatVersion() == null || file.formatVersion() != CONFIGURATION_FORMAT) {
            throw new InvalidDefinition("This configuration file must use format version 1");
        }
        validateKey(file.moduleKey());
        var definition = file.definition();
        if (definition == null) throw new InvalidDefinition("Module definition is required");
        definition.validate();
        var relationships = definition.relationships().stream().map(relationship ->
                relationship.targetModule().equals(file.moduleKey()) && !destination.equals(file.moduleKey())
                        ? new ModuleDefinition.Relationship(relationship.key(), relationship.label(), destination,
                                relationship.cardinality(), relationship.required(), relationship.hierarchical())
                        : relationship).toList();
        if (relationships.stream().anyMatch(relationship -> relationship.hierarchical()
                && !destination.equals(relationship.targetModule()))) {
            throw new InvalidDefinition("A hierarchy must target its own module");
        }
        return new ModuleDefinition(definition.name(), definition.fields(), definition.form(), definition.columns(),
                definition.dependencies(), relationships, definition.ownerOnlyRecords(), definition.navigation());
    }

    public Version published(String key) {
        return queryVersions("WHERE m.module_key = :key AND d.version = m.active_version")
                .param("key", key).query(this::mapVersion).optional().orElseThrow(Unavailable::new);
    }

    public List<Version> published() {
        return queryVersions("WHERE d.version = m.active_version ORDER BY m.module_key")
                .query(this::mapVersion).list();
    }

    void lockCatalog(boolean write) {
        database.sql("SELECT id FROM lifeos.configuration_catalog WHERE id = 1 FOR " + (write ? "UPDATE" : "SHARE"))
                .query(Integer.class).single();
    }

    private JdbcClient.StatementSpec queryVersions(String predicate) {
        return database.sql("""
                SELECT m.id, m.module_key, d.version, d.revision, d.definition
                FROM lifeos.modules m JOIN lifeos.module_versions d ON d.module_id = m.id
                """ + predicate);
    }

    private Version mapVersion(java.sql.ResultSet row, int number) throws java.sql.SQLException {
        return new Version(row.getObject("id", UUID.class), row.getString("module_key"),
                row.getInt("version"), row.getLong("revision"), json.readValue(row.getString("definition"), ModuleDefinition.class));
    }

    Optional<Version> openDraft(UUID module) {
        return queryVersions("WHERE m.id = :module AND d.published_at IS NULL")
                .param("module", module).query(this::mapVersion).optional();
    }

    Optional<Module> module(String key) {
        return database.sql("SELECT id, active_version FROM lifeos.modules WHERE module_key = :key")
                .param("key", key).query((row, number) -> new Module(row.getObject("id", UUID.class),
                        row.getObject("active_version", Integer.class))).optional();
    }

    private Module createModule(String key, UUID actor) {
        UUID id = UUID.randomUUID();
        database.sql("INSERT INTO lifeos.modules (id, module_key, created_by) VALUES (:id, :key, :actor)")
                .param("id", id).param("key", key).param("actor", actor).update();
        return new Module(id, null);
    }

    UUID administrator(SessionIdentity identity, String... permissions) {
        return database.sql("""
                SELECT u.id FROM lifeos.users u
                WHERE u.email = :email AND u.status = 'ACTIVE' AND u.auth_version = :version AND EXISTS (
                    SELECT 1 FROM lifeos.user_role_assignments ra
                    JOIN lifeos.role_permissions rp ON rp.role_id = ra.role_id
                    JOIN lifeos.permissions p ON p.id = rp.permission_id
                    WHERE ra.user_id = u.id AND ra.workspace_id IS NULL
                        AND p.code IN (:permissions) AND NOT p.workspace_scoped
                ) FOR SHARE OF u
                """).param("email", identity.getUsername()).param("version", identity.authVersion())
                .param("permissions", List.of(permissions)).query(UUID.class).optional()
                .orElseThrow(() -> new AccessDeniedException("Module permission required"));
    }

    private void validateKey(String key) {
        if (key == null || !key.matches("[a-z][a-z0-9_]{0,59}")) {
            throw new InvalidDefinition("Invalid module key");
        }
    }

    private void audit(UUID actor, UUID module, String action) {
        audit.success(actor, null, action, "module", module, UUID.randomUUID().toString());
    }

    record Module(UUID id, Integer activeVersion) {}

    public record Version(UUID id, String key, int version, long revision, ModuleDefinition definition) {}

    public record DraftComparison(Version draft, Version published) {}

    public record ConfigurationFile(Integer formatVersion, String moduleKey, ModuleDefinition definition) {}

    public static final class Unavailable extends RuntimeException {}

    public static final class Conflict extends RuntimeException {}
}
