package com.lifeos.identity.application;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OneTimeTokensTest {
    private final OneTimeTokens tokens = new OneTimeTokens();

    @Test
    void issuesCanonicalIndependentTokensAndStableDigests() {
        String first = tokens.issue();
        byte[] digest = tokens.digest(first);

        assertEquals(43, first.length());
        assertEquals(32, digest.length);
        assertArrayEquals(digest, tokens.digest(first));
        assertFalse(Arrays.equals(digest, tokens.digest(tokens.issue())));
    }

    @Test
    void rejectsMissingOversizedAndNonCanonicalTokens() {
        assertThrows(IllegalArgumentException.class, () -> tokens.digest(null));
        assertThrows(IllegalArgumentException.class, () -> tokens.digest("A".repeat(44)));
        assertThrows(IllegalArgumentException.class, () -> tokens.digest("A".repeat(42) + "="));
        assertThrows(IllegalArgumentException.class, () -> tokens.digest("A".repeat(42) + "B"));
    }
}
