package com.lifeos.identity.api;

import java.util.Set;
import java.util.UUID;

import com.lifeos.identity.application.RoleAdministration;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/roles")
class RoleAdministrationController {
    private final RoleAdministration roles;

    RoleAdministrationController(RoleAdministration roles) {
        this.roles = roles;
    }

    @GetMapping
    ResponseEntity<RoleAdministration.Catalog> list(@AuthenticationPrincipal SessionIdentity identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(roles.list(identity));
    }

    @PostMapping
    ResponseEntity<RoleAdministration.Definition> create(@AuthenticationPrincipal SessionIdentity identity,
                                                          @Valid @RequestBody Create request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(roles.create(identity, request.code(), request.scope(), request.name(), request.permissions()));
    }

    @PutMapping("/{id}")
    ResponseEntity<RoleAdministration.Definition> update(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("id") UUID id, @Valid @RequestBody Update request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(roles.update(identity, id, request.revision(), request.name(), request.permissions()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID id,
                                @RequestParam("revision") @PositiveOrZero long revision) {
        roles.delete(identity, id, revision);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(RoleAdministration.InvalidRole.class)
    ResponseEntity<Void> invalid() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(RoleAdministration.RoleUnavailable.class)
    ResponseEntity<Void> missing() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(RoleAdministration.RoleConflict.class)
    ResponseEntity<Void> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
    }

    record Create(@NotBlank @Pattern(regexp = RoleAdministration.CUSTOM_CODE_PATTERN) String code,
                  @NotNull RoleAdministration.Scope scope, @NotBlank @Size(max = 120) String name,
                  @NotEmpty @Size(max = 5) Set<@NotBlank @Size(max = 100) String> permissions) {}

    record Update(@NotNull @PositiveOrZero Long revision, @NotBlank @Size(max = 120) String name,
                  @NotEmpty @Size(max = 5) Set<@NotBlank @Size(max = 100) String> permissions) {}
}
