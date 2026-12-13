package com.lifeos.configuration.api;

import java.util.List;
import java.util.UUID;

import com.lifeos.configuration.application.GenericRecords;
import com.lifeos.configuration.application.RecordRelationships;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/modules/{module}/records/{source}/relationships/{key}")
class RecordRelationshipsController {
    private final RecordRelationships relationships;

    RecordRelationshipsController(RecordRelationships relationships) {
        this.relationships = relationships;
    }

    @GetMapping
    ResponseEntity<List<GenericRecords.Entry>> list(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("module") String module,
            @PathVariable("source") UUID source, @PathVariable("key") String key,
            @RequestParam(name = "after", required = false) UUID after) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(relationships.list(identity, workspace, module, source, key, after));
    }

    @PutMapping("/{target}")
    ResponseEntity<Void> link(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("module") String module,
            @PathVariable("source") UUID source, @PathVariable("key") String key, @PathVariable("target") UUID target) {
        relationships.link(identity, workspace, module, source, key, target);
        return ResponseEntity.noContent().build();
    }

    @PutMapping
    ResponseEntity<Void> replace(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("module") String module,
            @PathVariable("source") UUID source, @PathVariable("key") String key, @Valid @RequestBody Replace request) {
        relationships.replace(identity, workspace, module, source, key, request.targetId());
        return ResponseEntity.noContent().build();
    }

    record Replace(@NotNull UUID targetId) {}

    @DeleteMapping("/{target}")
    ResponseEntity<Void> unlink(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("workspaceId") UUID workspace, @PathVariable("module") String module,
            @PathVariable("source") UUID source, @PathVariable("key") String key, @PathVariable("target") UUID target) {
        relationships.unlink(identity, workspace, module, source, key, target);
        return ResponseEntity.noContent().build();
    }
}
