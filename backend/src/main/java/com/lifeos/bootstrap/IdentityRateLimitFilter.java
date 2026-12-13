package com.lifeos.bootstrap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Semaphore;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

/** Bounds expensive anonymous credential operations on the initial single-instance deployment. */
final class IdentityRateLimitFilter extends OncePerRequestFilter {
    private final Window login = new Window();
    private final Window redemption = new Window();
    private final Window passwordReset = new Window();
    private final Semaphore concurrent = new Semaphore(2);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        Window budget = switch (path) {
            case "/api/v1/auth/login" -> login;
            case "/api/v1/auth/invitations/redeem" -> redemption;
            case "/api/v1/auth/password/reset" -> passwordReset;
            default -> null;
        };
        if (!"POST".equals(request.getMethod()) || budget == null) {
            chain.doFilter(request, response);
            return;
        }

        boolean isLogin = budget == login;
        if (isLogin) {
            String password = request.getParameter("password");
            if (password == null || password.length() > 72
                    || password.getBytes(StandardCharsets.UTF_8).length > 72) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
        }

        if (!concurrent.tryAcquire()) {
            reject(response);
            return;
        }
        try {
            if (!budget.allow()) {
                reject(response);
                return;
            }
            chain.doFilter(request, response);
        } finally {
            concurrent.release();
        }
    }

    private void reject(HttpServletResponse response) {
        response.setHeader("Retry-After", "60");
        response.setStatus(429);
    }

    private static final class Window {
        private static final long MINUTE = Duration.ofMinutes(1).toNanos();
        private int remaining = 30;
        private long start = System.nanoTime();

        synchronized boolean allow() {
            long now = System.nanoTime();
            if (now - start >= MINUTE) {
                start = now;
                remaining = 30;
            }
            if (remaining == 0) {
                return false;
            }
            remaining--;
            return true;
        }
    }
}
