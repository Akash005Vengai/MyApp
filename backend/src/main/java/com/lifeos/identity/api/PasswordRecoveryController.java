package com.lifeos.identity.api;

import java.security.Principal;

import com.lifeos.identity.application.PasswordRecovery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class PasswordRecoveryController {
    private final PasswordRecovery passwords;

    PasswordRecoveryController(PasswordRecovery passwords) {
        this.passwords = passwords;
    }

    @PostMapping("/api/v1/admin/password-resets")
    ResponseEntity<PasswordRecovery.ResetCode> issue(Principal principal, @Valid @RequestBody ResetTarget request) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                    .body(passwords.issue(principal.getName(), request.email()));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Account unavailable");
        }
    }

    @PostMapping("/api/v1/auth/password/reset")
    ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request) {
        try {
            passwords.reset(request.token(), request.password());
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password reset could not be completed");
        }
    }

    record ResetTarget(@NotBlank @Email @Size(max = 254) String email) {}

    record ResetRequest(@NotBlank @Size(min = 43, max = 43) String token,
                        @NotBlank @Size(min = 12, max = 72) String password) {}
}
