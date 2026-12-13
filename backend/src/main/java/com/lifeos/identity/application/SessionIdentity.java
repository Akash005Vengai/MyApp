package com.lifeos.identity.application;

import java.io.Serial;
import java.util.List;

import org.springframework.security.core.userdetails.User;

public final class SessionIdentity extends User {
    @Serial
    private static final long serialVersionUID = 1L;

    private final long authVersion;

    SessionIdentity(String email, String passwordHash, long authVersion) {
        super(email, passwordHash, List.of());
        this.authVersion = authVersion;
    }

    public long authVersion() {
        return authVersion;
    }
}
