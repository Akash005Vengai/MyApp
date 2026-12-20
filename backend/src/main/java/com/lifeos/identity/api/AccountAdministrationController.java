package com.lifeos.identity.api;

import java.util.List;
import java.util.UUID;

import com.lifeos.identity.application.AccountAdministration;
import com.lifeos.identity.application.RoleAdministration;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
class AccountAdministrationController {
    private final AccountAdministration administration;

    AccountAdministrationController(AccountAdministration administration) {
        this.administration = administration;
    }

    @GetMapping
    ResponseEntity<List<AccountAdministration.AccountSummary>> list(
            @AuthenticationPrincipal SessionIdentity identity,
            @RequestParam(name = "after", required = false) UUID after,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        if (limit < 1 || limit > 100) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(administration.list(identity, after, limit));
    }

    @PutMapping("/{id}/status")
    ResponseEntity<Void> status(@AuthenticationPrincipal SessionIdentity identity,
                                @PathVariable("id") UUID id, @Valid @RequestBody StatusChange change) {
        administration.setStatus(identity, id, change.status());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/global-roles/{role}")
    ResponseEntity<Void> grant(@AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID id,
                               @PathVariable("role") String role) {
        administration.setRole(identity, id, role, true);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/global-roles/{role}")
    ResponseEntity<Void> revoke(@AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID id,
                                @PathVariable("role") String role) {
        administration.setRole(identity, id, role, false);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(AccountAdministration.AccountUnavailable.class)
    ResponseEntity<Void> missingAccount() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(AccountAdministration.AccountConflict.class)
    ResponseEntity<Void> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(RoleAdministration.InvalidRole.class)
    ResponseEntity<Void> invalidRole() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
    }

    record StatusChange(@NotNull AccountAdministration.AccountStatus status) {}
}
