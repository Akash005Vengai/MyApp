package com.lifeos.bootstrap;

import java.io.IOException;

import com.lifeos.identity.application.IdentityDirectory;
import com.lifeos.identity.application.SessionIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class SessionVersionFilter extends OncePerRequestFilter {
    private final IdentityDirectory directory;

    SessionVersionFilter(IdentityDirectory directory) {
        this.directory = directory;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && (!(authentication.getPrincipal() instanceof SessionIdentity identity)
                    || !directory.isSessionCurrent(identity))) {
            var session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
        }
        chain.doFilter(request, response);
    }
}
