package com.lifeos.configuration.application;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.lifeos.audit.application.AuditLog;
import com.lifeos.identity.application.ModulePublisher;
import com.lifeos.identity.application.SessionIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ModuleReleases {
    private final JdbcClient database;
    private final ModuleCatalog catalog;
    private final JsonMapper json;
    private final AuditLog audit;
    private final ModulePublisher modulePublisher;
    private final boolean allowSoloApproval;

    public ModuleReleases(JdbcClient database, ModuleCatalog catalog, JsonMapper json, AuditLog audit,
                         ModulePublisher modulePublisher,
                         @Value("${lifeos.releases.allow-solo-approval:false}") boolean allowSoloApproval) {
        this.database = database;
        this.catalog = catalog;
        this.json = json;
        this.audit = audit;
        this.modulePublisher = modulePublisher;
        this.allowSoloApproval = allowSoloApproval;
    }

    @Transactional
    public Overview list(SessionIdentity identity, String key) {
        catalog.administrator(identity, "module.configure", "release.approve", "module.publish");
        catalog.lockCatalog(false);
        var module = catalog.module(key).orElseThrow(ModuleCatalog.Unavailable::new);
        var releases = database.sql("""
                SELECT * FROM lifeos.module_releases WHERE module_id = :module AND NOT superseded
                ORDER BY submitted_at DESC, id LIMIT 30
                """).param("module", module.id())
                .query(this::map).list();
        return new Overview(module.activeVersion(), catalog.history(module.id()).stream()
                .map(version -> new PublishedVersion(version.version(), version.revision())).toList(), releases);
    }

    @Transactional
    public Release submit(SessionIdentity identity, String key, Kind kind, int version, long revision) {
        UUID actor = kind == Kind.PUBLISH ? catalog.administrator(identity, "module.configure") : publisher(identity);
        catalog.lockCatalog(true);
        var module = catalog.module(key).orElseThrow(ModuleCatalog.Unavailable::new);
        var candidate = candidate(module, kind, version, revision);
        candidate.definition().validate();
        if (kind == Kind.PUBLISH) requireForwardCompatibility(key, module, candidate);
        else requireVisibilityForRollback(key, candidate.definition());
        var existing = database.sql("""
                SELECT * FROM lifeos.module_releases
                WHERE module_id = :module AND kind = :kind
                    AND base_version IS NOT DISTINCT FROM CAST(:base AS INTEGER)
                    AND target_version = :target AND target_revision = :revision
                    AND NOT superseded AND state IN ('IN_REVIEW', 'APPROVED')
                """).param("module", module.id()).param("kind", kind.name()).param("base", module.activeVersion())
                .param("target", version).param("revision", revision).query(this::map).optional();
        if (existing.isPresent()) {
            Release release = existing.get();
            if (!release.soloApproval() || allowSoloApproval) return release;
            database.sql("UPDATE lifeos.module_releases SET superseded = TRUE WHERE id = :id")
                    .param("id", release.id()).update();
        }
        var submitted = database.sql("""
                INSERT INTO lifeos.module_releases
                    (id, module_id, base_version, target_version, target_revision, definition, kind, state, submitted_by)
                VALUES (:id, :module, :base, :target, :revision, CAST(:definition AS JSONB), :kind, 'IN_REVIEW', :actor)
                RETURNING *
                """).param("id", UUID.randomUUID()).param("module", module.id()).param("base", module.activeVersion())
                .param("target", version).param("revision", revision)
                .param("definition", json.writeValueAsString(candidate.definition()))
                .param("kind", kind.name()).param("actor", actor)
                .query(this::map).single();
        event(actor, submitted.id(), "release.submit." + kind.name());
        return submitted;
    }

    @Transactional
    public Release review(SessionIdentity identity, String key, UUID id, Decision decision, String comment) {
        UUID actor = catalog.administrator(identity, "release.approve");
        catalog.lockCatalog(true);
        var module = catalog.module(key).orElseThrow(ModuleCatalog.Unavailable::new);
        Release release = release(module.id(), id);
        if (release.state() != State.IN_REVIEW) throw new ModuleCatalog.Conflict();
        boolean solo = isContributor(release, actor);
        if (solo) {
            if (!allowSoloApproval) {
                throw new AccessDeniedException("Release reviewer must be independent");
            }
            publisher(identity);
        }
        if (decision == Decision.APPROVED) requireCurrent(module, release);
        var updated = database.sql("""
                UPDATE lifeos.module_releases SET state = :state, reviewed_by = :actor, reviewed_at = CURRENT_TIMESTAMP,
                    review_comment = :comment, solo_approval = :solo
                WHERE id = :id RETURNING *
                """).param("state", decision.name()).param("actor", actor).param("id", id).param("comment", comment)
                .param("solo", solo && decision == Decision.APPROVED).query(this::map).single();
        event(actor, id, solo && decision == Decision.APPROVED ? "release.approve.solo" : "release.review." + decision.name());
        return updated;
    }

    @Transactional
    public Release apply(SessionIdentity identity, String key, UUID id) {
        UUID actor = publisher(identity);
        catalog.lockCatalog(true);
        var module = catalog.module(key).orElseThrow(ModuleCatalog.Unavailable::new);
        Release release = release(module.id(), id);
        ModuleDefinition definition = checkApplicable(key, module, release);
        validateCatalog(Map.of(key, definition));
        Release applied = activate(actor, release, null);
        catalog.bumpRevision();
        return applied;
    }

    @Transactional
    public Batch applyBatch(SessionIdentity identity, UUID batchId, List<UUID> ids) {
        UUID actor = publisher(identity);
        if (batchId == null || ids == null || ids.size() < 2 || ids.size() > 20 || ids.stream().anyMatch(Objects::isNull)
                || new HashSet<>(ids).size() != ids.size()) {
            throw new InvalidDefinition("Select between 2 and 20 distinct releases");
        }

        catalog.lockCatalog(true);
        var existing = database.sql("""
                SELECT applied_by, applied_at FROM lifeos.module_release_batches WHERE id = :id
                """).param("id", batchId).query((row, index) -> new AppliedBatch(
                        row.getObject("applied_by", UUID.class), row.getObject("applied_at", OffsetDateTime.class))).optional();
        if (existing.isPresent()) {
            var batch = existing.get();
            if (!actor.equals(batch.actor())) throw new ModuleCatalog.Conflict();
            var entries = batchEntries(batchId);
            Set<UUID> appliedIds = new HashSet<>(entries.stream().map(BatchEntry::releaseId).toList());
            if (!appliedIds.equals(new HashSet<>(ids))) throw new ModuleCatalog.Conflict();
            return new Batch(batchId, batch.appliedAt(), entries);
        }

        var releases = database.sql("""
                SELECT r.*, m.module_key, m.active_version
                FROM lifeos.module_releases r JOIN lifeos.modules m ON m.id = r.module_id
                WHERE r.id IN (:ids) ORDER BY m.module_key, r.id
                """).param("ids", ids).query((row, index) -> new BatchCandidate(row.getString("module_key"),
                        new ModuleCatalog.Module(row.getObject("module_id", UUID.class),
                                row.getObject("active_version", Integer.class)), mapCurrent(row, index))).list();
        if (releases.size() != ids.size()) throw new ModuleCatalog.Unavailable();

        Map<String, ModuleDefinition> changes = new LinkedHashMap<>();
        for (var candidate : releases) {
            if (changes.containsKey(candidate.key())) {
                throw new InvalidDefinition("Select only one release per module");
            }
            changes.put(candidate.key(), checkApplicable(candidate.key(), candidate.module(), candidate.release()));
        }
        validateCatalog(changes);
        OffsetDateTime appliedAt = database.sql("""
                INSERT INTO lifeos.module_release_batches (id, applied_by) VALUES (:id, :actor) RETURNING applied_at
                """).param("id", batchId).param("actor", actor).query(OffsetDateTime.class).single();
        for (var candidate : releases) activate(actor, candidate.release(), batchId);
        catalog.bumpRevision();
        audit.success(actor, null, "release.batch.apply", "module_release_batch", batchId, UUID.randomUUID().toString());
        return new Batch(batchId, appliedAt, batchEntries(batchId));
    }

    private List<BatchEntry> batchEntries(UUID batchId) {
        return database.sql("""
                SELECT r.id, m.module_key, r.target_version, r.kind
                FROM lifeos.module_releases r JOIN lifeos.modules m ON m.id = r.module_id
                WHERE r.batch_id = :batch ORDER BY m.module_key
                """).param("batch", batchId).query((row, index) -> new BatchEntry(row.getObject("id", UUID.class),
                        row.getString("module_key"), row.getInt("target_version"), Kind.valueOf(row.getString("kind")))).list();
    }

    private void validateCatalog(Map<String, ModuleDefinition> changes) {
        Map<String, ModuleDefinition> proposed = new LinkedHashMap<>();
        for (var active : catalog.published()) proposed.put(active.key(), active.definition());
        proposed.putAll(changes);
        ModuleDependencies.validate(proposed);
    }

    private UUID publisher(SessionIdentity identity) {
        UUID actor = catalog.administrator(identity, "module.publish");
        if (!modulePublisher.allows(identity)) {
            throw new AccessDeniedException("Module publication is restricted to the designated Super Admin");
        }
        return actor;
    }

    private ModuleDefinition checkApplicable(String key, ModuleCatalog.Module module, Release release) {
        if (release.state() != State.APPROVED || (release.soloApproval() && !allowSoloApproval)) {
            throw new ModuleCatalog.Conflict();
        }
        var candidate = requireCurrent(module, release);
        candidate.definition().validate();
        if (release.kind() == Kind.PUBLISH) {
            requireForwardCompatibility(key, module, candidate);
        } else {
            requireVisibilityForRollback(key, candidate.definition());
            requireRollbackCompatibility(module.id(), candidate.definition());
            requireRelationshipCompatibility(module.id(), candidate.definition());
        }
        if (candidate.definition().ownerOnlyRecords() && database.sql("""
                SELECT EXISTS (SELECT 1 FROM lifeos.record_relationships link
                    JOIN lifeos.records target ON target.id = link.target_id
                    WHERE link.target_module_id = :module AND link.owner_id <> target.owner_id)
                """).param("module", module.id()).query(Boolean.class).single()) {
            throw new InvalidDefinition("Resolve links from other owners before restricting record visibility");
        }
        requireRequiredLinks(module.id(), candidate.definition());
        return candidate.definition();
    }

    private Release activate(UUID actor, Release release, UUID batch) {
        catalog.activate(release.moduleId(), release.targetVersion(), release.kind() == Kind.PUBLISH);
        var applied = database.sql("""
                UPDATE lifeos.module_releases SET state = 'PUBLISHED', applied_by = :actor, applied_at = CURRENT_TIMESTAMP,
                    batch_id = :batch WHERE id = :id RETURNING *
                """).param("actor", actor).param("id", release.id()).param("batch", batch).query(this::map).single();
        database.sql("""
                UPDATE lifeos.module_releases SET superseded = TRUE
                WHERE module_id = :module AND NOT superseded AND state IN ('IN_REVIEW', 'APPROVED')
                """).param("module", release.moduleId()).update();
        event(actor, release.id(), release.kind() == Kind.ROLLBACK ? "release.rollback" : "release.publish");
        return applied;
    }

    private ModuleCatalog.Version candidate(ModuleCatalog.Module module, Kind kind, int version, long revision) {
        ModuleCatalog.Version target;
        if (kind == Kind.PUBLISH) {
            target = catalog.openDraft(module.id()).orElseThrow(ModuleCatalog.Conflict::new);
        } else {
            if (module.activeVersion() == null || version == module.activeVersion()) throw new ModuleCatalog.Conflict();
            target = catalog.publishedVersion(module.id(), version);
        }
        if (target.version() != version || target.revision() != revision) throw new ModuleCatalog.Conflict();
        return target;
    }

    private ModuleCatalog.Version requireCurrent(ModuleCatalog.Module module, Release release) {
        if (!Objects.equals(module.activeVersion(), release.baseVersion())) throw new ModuleCatalog.Conflict();
        return candidate(module, release.kind(), release.targetVersion(), release.targetRevision());
    }

    private void requireForwardCompatibility(String key, ModuleCatalog.Module module, ModuleCatalog.Version candidate) {
        if (module.activeVersion() != null
                && !candidate.definition().acceptsExistingRecordsFrom(catalog.published(key).definition())) {
            throw new InvalidDefinition("New definition would invalidate previously accepted records");
        }
    }

    private void requireVisibilityForRollback(String key, ModuleDefinition candidate) {
        var current = catalog.published(key).definition();
        var prior = candidate.indexedFields();
        if (current.ownerOnlyRecords() && !candidate.ownerOnlyRecords() || (!candidate.ownerOnlyRecords()
                && current.fields().stream().filter(ModuleDefinition.Field::ownerOnly)
                        .anyMatch(field -> prior.containsKey(field.id()) && !prior.get(field.id()).ownerOnly()))) {
            throw new InvalidDefinition("Rollback would expose owner-only records or fields");
        }
    }

    private void requireRollbackCompatibility(UUID module, ModuleDefinition definition) {
        UUID after = null;
        while (true) {
            var rows = database.sql("""
                    SELECT id, data FROM lifeos.records WHERE module_id = :module
                        AND (CAST(:after AS UUID) IS NULL OR id > CAST(:after AS UUID))
                    ORDER BY id LIMIT 250
                    """).param("module", module).param("after", after)
                    .query((row, index) -> new Stored(row.getObject("id", UUID.class), row.getString("data"))).list();
            for (Stored row : rows) {
                try {
                    definition.validateRecord(json.readValue(row.data(), new TypeReference<Map<String, Object>>() {}));
                } catch (InvalidDefinition incompatible) {
                    throw new InvalidDefinition("Rollback would invalidate existing records");
                }
            }
            if (rows.size() < 250) return;
            after = rows.getLast().id();
        }
    }

    private void requireRelationshipCompatibility(UUID module, ModuleDefinition definition) {
        var definitions = definition.indexedRelationships();
        var existing = database.sql("""
                SELECT DISTINCT r.relationship_key, m.module_key, r.source_single, r.target_single, r.hierarchical
                FROM lifeos.record_relationships r JOIN lifeos.modules m ON m.id = r.target_module_id
                WHERE r.source_module_id = :module
                """).param("module", module).query((row, index) -> new StoredLink(row.getString("relationship_key"),
                        row.getString("module_key"), row.getBoolean("source_single"), row.getBoolean("target_single"), row.getBoolean("hierarchical"))).list();
        for (StoredLink link : existing) {
            var target = definitions.get(link.key());
            if (target == null || !target.targetModule().equals(link.module())
                    || link.sourceSingle() != target.cardinality().sourceSingle()
                    || link.targetSingle() != target.cardinality().targetSingle()
                    || link.hierarchical() != target.hierarchical()) {
                throw new InvalidDefinition("Rollback would invalidate existing record relationships");
            }
        }
    }

    private void requireRequiredLinks(UUID module, ModuleDefinition definition) {
        for (var relationship : definition.relationships()) {
            if (!relationship.required()) continue;
            boolean missing = database.sql("""
                    SELECT EXISTS (
                        SELECT 1 FROM lifeos.records source
                        WHERE source.module_id = :module AND source.archived_at IS NULL AND NOT EXISTS (
                            SELECT 1 FROM lifeos.record_relationships r
                            JOIN lifeos.records target ON target.id = r.target_id
                            JOIN lifeos.modules m ON m.id = r.target_module_id
                            WHERE r.source_id = source.id AND r.relationship_key = :key
                              AND target.archived_at IS NULL AND m.module_key = :target
                        )
                    )
                    """).param("module", module).param("key", relationship.key())
                    .param("target", relationship.targetModule()).query(Boolean.class).single();
            if (missing) throw new InvalidDefinition("Existing records need a target for relationship " + relationship.key());
        }
    }

    private Release release(UUID module, UUID id) {
        return database.sql("SELECT * FROM lifeos.module_releases WHERE module_id = :module AND id = :id")
                .param("module", module).param("id", id)
                .query(this::mapCurrent).optional().orElseThrow(ModuleCatalog.Unavailable::new);
    }

    private boolean isContributor(Release release, UUID actor) {
        if (actor.equals(release.submittedBy())) return true;
        return release.kind() == Kind.PUBLISH && database.sql("""
                SELECT EXISTS (SELECT 1 FROM lifeos.module_version_authors
                    WHERE module_id = :module AND version = :version AND author_id = :actor)
                """).param("module", release.moduleId()).param("version", release.targetVersion())
                .param("actor", actor).query(Boolean.class).single();
    }

    private Release map(ResultSet row, int index) throws SQLException {
        return new Release(row.getObject("id", UUID.class), row.getObject("module_id", UUID.class),
                row.getObject("base_version", Integer.class), row.getInt("target_version"), row.getLong("target_revision"),
                Kind.valueOf(row.getString("kind")), State.valueOf(row.getString("state")),
                row.getObject("submitted_by", UUID.class), row.getObject("submitted_at", OffsetDateTime.class),
                row.getObject("reviewed_by", UUID.class), row.getString("review_comment"), row.getBoolean("solo_approval"),
                json.readValue(row.getString("definition"), ModuleDefinition.class), row.getObject("batch_id", UUID.class));
    }

    private Release mapCurrent(ResultSet row, int index) throws SQLException {
        if (row.getBoolean("superseded")) throw new ModuleCatalog.Conflict();
        return map(row, index);
    }

    private void event(UUID actor, UUID id, String action) {
        audit.success(actor, null, action, "module_release", id, UUID.randomUUID().toString());
    }

    public enum Kind { PUBLISH, ROLLBACK }

    public enum State { IN_REVIEW, CHANGES_REQUESTED, APPROVED, PUBLISHED }

    public enum Decision { APPROVED, CHANGES_REQUESTED }

    public record Overview(Integer activeVersion, List<PublishedVersion> publishedVersions, List<Release> releases) {}

    public record PublishedVersion(int version, long revision) {}

    public record Release(UUID id, UUID moduleId, Integer baseVersion, int targetVersion, long targetRevision,
                          Kind kind, State state, UUID submittedBy, OffsetDateTime submittedAt, UUID reviewedBy,
                          String reviewComment, boolean soloApproval, ModuleDefinition definition, UUID batchId) {}

    public record Batch(UUID id, OffsetDateTime appliedAt, List<BatchEntry> releases) {}

    public record BatchEntry(UUID releaseId, String moduleKey, int version, Kind kind) {}

    private record BatchCandidate(String key, ModuleCatalog.Module module, Release release) {}

    private record AppliedBatch(UUID actor, OffsetDateTime appliedAt) {}

    private record Stored(UUID id, String data) {}

    private record StoredLink(String key, String module, boolean sourceSingle, boolean targetSingle, boolean hierarchical) {}
}
