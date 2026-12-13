package com.lifeos.feedback.api;

import java.util.List;
import java.util.UUID;

import com.lifeos.feedback.application.PrivateFeedback;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FeedbackController {
    private final PrivateFeedback feedback;

    FeedbackController(PrivateFeedback feedback) {
        this.feedback = feedback;
    }

    @GetMapping("/api/v1/feedback")
    ResponseEntity<List<PrivateFeedback.Item>> own(@AuthenticationPrincipal SessionIdentity identity,
            @RequestParam(name = "after", required = false) UUID after) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(feedback.list(identity, false, after, 20));
    }

    @PostMapping("/api/v1/feedback")
    ResponseEntity<PrivateFeedback.Item> submit(@AuthenticationPrincipal SessionIdentity identity,
                                               @Valid @RequestBody Submission request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(feedback.submit(identity, request.title(), request.description()));
    }

    @GetMapping("/api/v1/admin/feedback")
    ResponseEntity<List<PrivateFeedback.Item>> review(@AuthenticationPrincipal SessionIdentity identity,
            @RequestParam(name = "after", required = false) UUID after) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(feedback.list(identity, true, after, 20));
    }

    @PutMapping("/api/v1/admin/feedback/{id}/status")
    ResponseEntity<PrivateFeedback.Item> update(@AuthenticationPrincipal SessionIdentity identity,
            @PathVariable("id") UUID id, @Valid @RequestBody Review request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(feedback.update(identity, id, request.revision(), request.status()));
    }

    @ExceptionHandler(PrivateFeedback.Conflict.class)
    ResponseEntity<Void> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(PrivateFeedback.UnknownItem.class)
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    record Submission(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 4000) String description) {}
    record Review(@NotNull @PositiveOrZero Long revision, @NotNull PrivateFeedback.Status status) {}
}
