package com.lifeos.configuration.api;

import java.io.IOException;

import com.lifeos.configuration.application.ModuleCatalog;
import com.lifeos.configuration.application.ModuleDefinition;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/modules/{key}")
class ModuleAdminController {
    private static final int MAX_CONFIGURATION_BYTES = 512 * 1024;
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

    @GetMapping("/configuration")
    ResponseEntity<ModuleCatalog.ConfigurationFile> download(@AuthenticationPrincipal SessionIdentity identity,
                                                           @PathVariable("key") String key) {
        var file = catalog.exportConfiguration(identity, key);
        var filename = ContentDisposition.attachment().filename(file.moduleKey() + ".lifeos.json").build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, filename.toString()).body(file);
    }

    @PostMapping(path = "/configuration/import-preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ModuleDefinition> importPreview(@AuthenticationPrincipal SessionIdentity identity,
                                                   @PathVariable("key") String key, HttpServletRequest request) throws IOException {
        byte[] document = request.getInputStream().readNBytes(MAX_CONFIGURATION_BYTES + 1);
        if (document.length > MAX_CONFIGURATION_BYTES) {
            return ResponseEntity.status(413).cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.prepareImport(identity, key, document));
    }

    @PutMapping("/draft")
    ResponseEntity<ModuleCatalog.Version> draft(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("key") String key, @Valid @RequestBody SaveDraft request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(catalog.draft(identity, key, request.version(), request.revision(), request.definition()));
    }

    record SaveDraft(@Positive Integer version, @PositiveOrZero Long revision, @NotNull ModuleDefinition definition) {}

}
