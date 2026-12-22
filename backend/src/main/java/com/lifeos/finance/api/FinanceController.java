package com.lifeos.finance.api;

import java.util.UUID;

import com.lifeos.finance.application.PersonalLedger;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/finance")
class FinanceController {
    private final PersonalLedger ledger;

    FinanceController(PersonalLedger ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/ledger")
    ResponseEntity<PersonalLedger.Ledger> get(@AuthenticationPrincipal SessionIdentity identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ledger.get(identity));
    }

    @PostMapping("/accounts")
    ResponseEntity<PersonalLedger.Account> create(@AuthenticationPrincipal SessionIdentity identity,
                                                  @Valid @RequestBody CreateAccount request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ledger.createAccount(identity, request.requestId(), request.name(), request.currency()));
    }

    @PostMapping("/transactions")
    ResponseEntity<PersonalLedger.Transaction> post(@AuthenticationPrincipal SessionIdentity identity,
                                                     @Valid @RequestBody PostTransaction request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ledger.post(identity, request.requestId(), request.kind(), request.fromAccountId(), request.toAccountId(),
                        request.amount(), request.note()));
    }

    @ExceptionHandler(PersonalLedger.Unavailable.class)
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(PersonalLedger.Conflict.class)
    ResponseEntity<Void> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(PersonalLedger.InvalidEntry.class)
    ResponseEntity<ProblemDetail> invalid(PersonalLedger.InvalidEntry error) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, error.getMessage()));
    }

    record CreateAccount(@NotNull UUID requestId, @NotBlank @Size(max = 120) String name,
                         @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {}

    record PostTransaction(@NotNull UUID requestId, @NotNull PersonalLedger.Kind kind, UUID fromAccountId,
                           UUID toAccountId, @NotBlank @Size(max = 20) String amount, @Size(max = 200) String note) {}
}
