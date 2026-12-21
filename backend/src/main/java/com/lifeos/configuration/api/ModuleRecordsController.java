package com.lifeos.configuration.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.lifeos.configuration.application.GenericRecords;
import com.lifeos.configuration.application.ModuleCatalog;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/modules")
class ModuleRecordsController {
    private final GenericRecords records;

    ModuleRecordsController(GenericRecords records) {
        this.records = records;
    }

    @GetMapping
    ResponseEntity<List<ModuleCatalog.Version>> modules(@AuthenticationPrincipal SessionIdentity identity,
                                                        @PathVariable("workspaceId") UUID workspace) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(records.modules(identity, workspace));
    }

    @GetMapping("/{key}/records")
    ResponseEntity<List<GenericRecords.Entry>> list(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key,
            @RequestParam(name = "after", required = false) UUID after,
            @RequestParam(name = "limit", defaultValue = "50") int limit,
            @RequestParam(name = "archived", defaultValue = "false") boolean archived,
            @RequestParam(name = "q", defaultValue = "") String search,
            @RequestParam(name = "field", required = false) String field,
            @RequestParam(name = "value", required = false) String value) {
        if (limit < 1 || limit > 100 || search.length() > 120 || search.indexOf('\0') >= 0
                || (field == null) != (value == null) || (field != null && !field.matches("[a-z][a-z0-9_]{0,59}"))
                || (value != null && (value.length() > 4000 || value.indexOf('\0') >= 0))) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(records.list(identity, workspace, key, after, limit, archived, search.strip(), field, value));
    }

    @GetMapping("/{key}/records/{id}")
    ResponseEntity<GenericRecords.Entry> get(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key, @PathVariable("id") UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(records.get(identity, workspace, key, id));
    }

    @PostMapping("/{key}/records")
    ResponseEntity<GenericRecords.Entry> create(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key,
            @Valid @RequestBody RecordData request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(records.create(identity, workspace, key, request.data(), request.links()));
    }

    @PutMapping("/{key}/records/{id}")
    ResponseEntity<GenericRecords.Entry> update(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key,
            @PathVariable("id") UUID id, @Valid @RequestBody RecordUpdate request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(records.update(identity, workspace, key, id, request.revision(), request.data()));
    }

    @PostMapping("/{key}/records/{id}/archive")
    ResponseEntity<Void> archive(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key,
            @PathVariable("id") UUID id, @Valid @RequestBody Revision request) {
        records.archive(identity, workspace, key, id, request.revision());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{key}/records/{id}/restore")
    ResponseEntity<GenericRecords.Entry> restore(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("key") String key,
            @PathVariable("id") UUID id, @Valid @RequestBody RecordRestore request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(records.restore(identity, workspace, key, id, request.revision(), request.links()));
    }

    record RecordData(@NotNull Map<String, Object> data, Map<String, List<UUID>> links) {}

    record RecordUpdate(@NotNull @PositiveOrZero Long revision, @NotNull Map<String, Object> data) {}

    record RecordRestore(@NotNull @PositiveOrZero Long revision, Map<String, List<UUID>> links) {}

    record Revision(@NotNull @PositiveOrZero Long revision) {}
}
