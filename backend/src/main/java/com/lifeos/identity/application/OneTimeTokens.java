package com.lifeos.identity.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/** Creates short, single-use bearer secrets whose digests can be stored in PostgreSQL. */
final class OneTimeTokens {
    private static final int TOKEN_BYTES = 32;
    private static final int ENCODED_LENGTH = 43;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecureRandom random = new SecureRandom();

    String issue() {
        var bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    byte[] digest(String token) {
        if (token == null || token.length() != ENCODED_LENGTH) {
            throw new IllegalArgumentException("Invalid one-time token");
        }

        byte[] bytes = decodeCanonicalToken(token);
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private byte[] decodeCanonicalToken(String token) {
        byte[] bytes;
        try {
            bytes = DECODER.decode(token);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid one-time token", exception);
        }
        if (bytes.length != TOKEN_BYTES || !token.equals(ENCODER.encodeToString(bytes))) {
            throw new IllegalArgumentException("Invalid one-time token");
        }
        return bytes;
    }
}
