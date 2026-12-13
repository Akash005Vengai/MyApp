package com.lifeos.identity.api;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import com.lifeos.identity.application.SessionIdentity;
import com.lifeos.identity.application.WebSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class SessionController {
    private final WebSessions sessions;

    SessionController(WebSessions sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/v1/me/sessions")
    ResponseEntity<List<WebSessions.SessionSummary>> list(Principal principal, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sessions.list(principal.getName(), currentSessionId(request)));
    }

    @DeleteMapping("/api/v1/me/sessions/{id}")
    ResponseEntity<Void> revoke(Principal principal, HttpServletRequest request, @PathVariable("id") UUID id) {
        if (!sessions.revoke(principal.getName(), currentSessionId(request), id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api/v1/me/sessions")
    ResponseEntity<Void> revokeAll(@AuthenticationPrincipal SessionIdentity principal, HttpServletRequest request) {
        sessions.revokeAll(principal.getUsername(), principal.authVersion());
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.noContent().build();
    }

    private String currentSessionId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return session.getId();
    }
}
