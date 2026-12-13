package com.lifeos.configuration.api;

import java.util.List;
import java.util.UUID;

import com.lifeos.configuration.application.ModuleReleases;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReleaseBatchController {
    private final ModuleReleases releases;

    ReleaseBatchController(ModuleReleases releases) {
        this.releases = releases;
    }

    @PostMapping("/api/v1/admin/module-release-batches")
    ResponseEntity<ModuleReleases.Batch> apply(@AuthenticationPrincipal SessionIdentity identity,
                                               @Valid @RequestBody ApplyBatch request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(releases.applyBatch(identity, request.batchId(), request.releaseIds()));
    }

    record ApplyBatch(@NotNull UUID batchId, @NotNull @Size(min = 2, max = 20) List<@NotNull UUID> releaseIds) {}
}
