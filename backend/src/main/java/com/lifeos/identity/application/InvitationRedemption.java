package com.lifeos.identity.application;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvitationRedemption {
    private final JdbcClient database;
    private final OneTimeTokens tokens = new OneTimeTokens();
    private final Accounts accounts;

    InvitationRedemption(JdbcClient database, Accounts accounts) {
        this.database = database;
        this.accounts = accounts;
    }

    @Transactional
    public UUID redeem(String token, String displayName, String password, String requestId) {
        byte[] digest = tokens.digest(token);
        if (requestId == null || requestId.isBlank() || requestId.length() > 80) {
            throw new IllegalArgumentException("Invalid request identifier");
        }

        Invitation invitation = consumeInvitation(digest);
        var account = accounts.create(invitation.email(), displayName, accounts.passwordHash(password));
        accounts.audit(account.userId(), account.workspaceId(), "invitation.redeem",
                "invitation", invitation.id(), requestId);
        return account.userId();
    }

    private Invitation consumeInvitation(byte[] digest) {
        return database.sql("""
                UPDATE lifeos.user_invitations
                SET redeemed_at = statement_timestamp()
                WHERE digest = :digest AND redeemed_at IS NULL AND revoked_at IS NULL
                    AND expires_at > statement_timestamp()
                RETURNING id, email
                """)
                .param("digest", digest)
                .query((row, number) -> new Invitation(row.getObject("id", UUID.class), row.getString("email")))
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Invalid one-time token"));
    }

    private record Invitation(UUID id, String email) {}
}
