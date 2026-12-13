package com.lifeos.configuration.api;

import java.util.UUID;

import com.lifeos.configuration.application.ModuleReleases;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/modules/{key}/releases")
class ModuleReleaseController {
    private final ModuleReleases releases;

    ModuleReleaseController(ModuleReleases releases) {
        this.releases = releases;
    }

    @GetMapping
    ResponseEntity<ModuleReleases.Overview> list(@AuthenticationPrincipal SessionIdentity identity,
                                                @PathVariable("key") String key) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(releases.list(identity, key));
    }

    @PostMapping
    ResponseEntity<ModuleReleases.Release> submit(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("key") String key, @Valid @RequestBody Submission request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(releases.submit(identity, key, request.kind(), request.version(), request.revision()));
    }

    @PostMapping("/{id}/review")
    ResponseEntity<ModuleReleases.Release> review(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("key") String key, @PathVariable("id") UUID id, @Valid @RequestBody Review request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(releases.review(identity, key, id, request.decision(), request.comment()));
    }

    @PostMapping("/{id}/apply")
    ResponseEntity<ModuleReleases.Release> apply(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("key") String key, @PathVariable("id") UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(releases.apply(identity, key, id));
    }

    record Submission(@NotNull ModuleReleases.Kind kind, @NotNull @Positive Integer version,
                      @NotNull @PositiveOrZero Long revision) {}

    record Review(@NotNull ModuleReleases.Decision decision, @Size(max = 1000) String comment) {}
}
