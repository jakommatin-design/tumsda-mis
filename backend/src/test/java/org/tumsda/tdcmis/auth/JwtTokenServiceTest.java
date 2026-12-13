package org.tumsda.tdcmis.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenServiceTest {
    private static final String SECRET = "a-private-test-signing-key-with-at-least-32-bytes";

    private final JwtTokenService tokens = new JwtTokenService(new ObjectMapper(), SECRET);

    @Test
    void issuesVerifiableJwtWithSessionAndUserIdentity() {
        String token = tokens.issue("session-id", "user-id", Instant.now().plusSeconds(120));

        JwtTokenService.TokenClaims claims = tokens.verify(token);

        assertEquals("session-id", claims.sessionId());
        assertEquals("user-id", claims.userId());
    }

    @Test
    void rejectsTamperedExpiredAndMalformedTokens() {
        String token = tokens.issue("session-id", "user-id", Instant.now().plusSeconds(120));
        String[] parts = token.split("\\.");
        parts[2] = (parts[2].startsWith("a") ? "b" : "a") + parts[2].substring(1);

        assertNull(tokens.verify(String.join(".", parts)));
        assertNull(tokens.verify(tokens.issue("session-id", "user-id", Instant.now().minusSeconds(1))));
        assertNull(tokens.verify("not.a.jwt"));
    }

    @Test
    void refusesWeakConfiguredSigningSecrets() {
        assertThrows(IllegalArgumentException.class,
                () -> new JwtTokenService(new ObjectMapper(), "too-short"));
    }
}
