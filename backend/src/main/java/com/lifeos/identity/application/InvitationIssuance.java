package com.lifeos.identity.application;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvitationIssuance {
    private final JdbcClient database;
    private final Accounts accounts;
    private final OneTimeTokens tokens = new OneTimeTokens();

    InvitationIssuance(JdbcClient database, Accounts accounts) {
        this.database = database;
        this.accounts = accounts;
    }

    @Transactional
    public IssuedInvitation issue(String issuerEmail, String recipientEmail, String requestId) {
        String email = Accounts.normalizedEmail(recipientEmail);
        UUID id = UUID.randomUUID();
        String token = tokens.issue();
        var row = database.sql("""
                INSERT INTO lifeos.user_invitations (id, email, digest, issuer_id, expires_at)
                SELECT :id, :email, :digest, u.id, CURRENT_TIMESTAMP + INTERVAL '24 hours'
                FROM lifeos.users u
                WHERE u.email = :issuer AND u.status = 'ACTIVE'
                  AND %s
                RETURNING issuer_id, expires_at
                """.formatted(IdentityDirectory.GLOBAL_INVITE_GRANT))
                .param("id", id).param("email", email).param("digest", tokens.digest(token))
                .param("issuer", issuerEmail).param("invitePermission", "user.invite")
                .query((result, number) -> new Issuer(
                        result.getObject("issuer_id", UUID.class), result.getObject("expires_at", OffsetDateTime.class)))
                .optional()
                .orElseThrow(() -> new AccessDeniedException("Invitation permission required"));
        accounts.audit(row.id(), null, "invitation.issue", "invitation", id, requestId);
        return new IssuedInvitation(id, token, row.expiresAt());
    }

    private record Issuer(UUID id, OffsetDateTime expiresAt) {}

    public record IssuedInvitation(UUID id, String token, OffsetDateTime expiresAt) {}
}
