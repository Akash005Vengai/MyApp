package com.lifeos.configuration.api;

import com.lifeos.configuration.application.ModuleCatalog;
import com.lifeos.configuration.application.ModuleDefinition;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/modules/{key}")
class ModuleAdminController {
    private final ModuleCatalog catalog;

    ModuleAdminController(ModuleCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/draft")
    ResponseEntity<ModuleCatalog.Version> getDraft(@AuthenticationPrincipal SessionIdentity identity,
                                                 @PathVariable("key") String key) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.getDraft(identity, key));
    }

    @GetMapping("/draft/comparison")
    ResponseEntity<ModuleCatalog.DraftComparison> compareDraft(@AuthenticationPrincipal SessionIdentity identity,
                                                               @PathVariable("key") String key) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.compareDraft(identity, key));
    }

    @PutMapping("/draft")
    ResponseEntity<ModuleCatalog.Version> draft(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("key") String key, @Valid @RequestBody SaveDraft request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(catalog.draft(identity, key, request.version(), request.revision(), request.definition()));
    }

    record SaveDraft(@Positive Integer version, @PositiveOrZero Long revision, @NotNull ModuleDefinition definition) {}

}
