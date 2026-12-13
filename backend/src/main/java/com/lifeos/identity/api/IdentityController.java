package com.lifeos.identity.api;

import java.security.Principal;
import java.util.UUID;

import com.lifeos.identity.application.IdentityDirectory;
import com.lifeos.identity.application.InvitationIssuance;
import com.lifeos.identity.application.InvitationRedemption;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class IdentityController {
    private final InvitationIssuance issuance;
    private final InvitationRedemption redemption;
    private final IdentityDirectory directory;

    IdentityController(InvitationIssuance issuance, InvitationRedemption redemption, IdentityDirectory directory) {
        this.issuance = issuance;
        this.redemption = redemption;
        this.directory = directory;
    }

    @GetMapping("/api/v1/auth/csrf")
    ResponseEntity<CsrfResponse> csrf(CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(csrf.getHeaderName(), csrf.getToken()));
    }

    @GetMapping("/api/v1/me")
    ResponseEntity<IdentityDirectory.Profile> me(@AuthenticationPrincipal SessionIdentity principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(directory.profile(principal));
    }

    @PostMapping("/api/v1/admin/invitations")
    ResponseEntity<InvitationIssuance.IssuedInvitation> issue(
            Principal principal, @Valid @RequestBody IssueRequest request) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                    .body(issuance.issue(principal.getName(), request.email(), UUID.randomUUID().toString()));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid email address");
        }
    }

    @PostMapping("/api/v1/auth/invitations/redeem")
    ResponseEntity<Void> redeem(@Valid @RequestBody RedeemRequest request) {
        try {
            redemption.redeem(request.token(), request.displayName(), request.password(), UUID.randomUUID().toString());
            return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).build();
        } catch (IllegalArgumentException | DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invitation could not be redeemed");
        }
    }

    record CsrfResponse(String headerName, String token) {}

    record IssueRequest(@NotBlank @Email @Size(max = 254) String email) {}

    record RedeemRequest(@NotBlank @Size(min = 43, max = 43) String token,
                         @NotBlank @Size(max = 120) String displayName,
                         @NotBlank @Size(min = 12, max = 72) String password) {}
}
