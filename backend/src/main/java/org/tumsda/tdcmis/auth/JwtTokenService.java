package org.tumsda.tdcmis.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtTokenService {
    private static final String ISSUER = "tumsda-mis";
    private static final String ALGORITHM = "HmacSHA256";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final ObjectMapper objectMapper;
    private final byte[] signingKey;

    public JwtTokenService(ObjectMapper objectMapper, @Value("${tumsda.auth.jwt-secret:}") String configuredSecret) {
        this.objectMapper = objectMapper;
        if (configuredSecret == null || configuredSecret.isBlank()) {
            this.signingKey = new byte[32];
            SECURE_RANDOM.nextBytes(signingKey);
            System.getLogger(JwtTokenService.class.getName()).log(System.Logger.Level.WARNING,
                    "TUMSDA_AUTH_JWT_SECRET is not configured; active sessions will be invalidated when the API restarts");
        } else {
            byte[] candidate = configuredSecret.getBytes(StandardCharsets.UTF_8);
            if (candidate.length < 32) {
                throw new IllegalArgumentException("TUMSDA_AUTH_JWT_SECRET must contain at least 32 UTF-8 bytes");
            }
            this.signingKey = candidate;
        }
    }

    public String issue(String sessionId, String userId, Instant expiresAt) {
        Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
        Map<String, Object> claims = Map.of(
                "iss", ISSUER,
                "sub", userId,
                "sid", sessionId,
                "jti", UUID.randomUUID().toString(),
                "iat", Instant.now().getEpochSecond(),
                "exp", expiresAt.getEpochSecond());
        String encodedHeader = encodeJson(header);
        String encodedClaims = encodeJson(claims);
        String unsignedToken = encodedHeader + "." + encodedClaims;
        return unsignedToken + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(unsignedToken));
    }

    public TokenClaims verify(String token) {
        if (token == null || token.length() > 2048) return null;
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) return null;
        try {
            Map<String, Object> header = objectMapper.readValue(decode(parts[0]), new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg")) || !"JWT".equals(header.get("typ"))) return null;
            byte[] providedSignature = decode(parts[2]);
            byte[] expectedSignature = sign(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expectedSignature, providedSignature)) return null;
            Map<String, Object> claims = objectMapper.readValue(decode(parts[1]), new TypeReference<>() {});
            if (!ISSUER.equals(claims.get("iss"))) return null;
            String sessionId = claims.get("sid") instanceof String value ? value : null;
            String userId = claims.get("sub") instanceof String value ? value : null;
            Object expiry = claims.get("exp");
            if (sessionId == null || userId == null || !(expiry instanceof Number number)) return null;
            Instant expiresAt = Instant.ofEpochSecond(number.longValue());
            if (!expiresAt.isAfter(Instant.now())) return null;
            return new TokenClaims(sessionId, userId, expiresAt);
        } catch (IllegalArgumentException | IOException exception) {
            return null;
        }
    }

    private String encodeJson(Object value) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(objectMapper.writeValueAsBytes(value));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not encode authentication token", exception);
        }
    }

    private byte[] decode(String value) {
        return Base64.getUrlDecoder().decode(value);
    }

    private byte[] sign(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(signingKey, ALGORITHM));
            return mac.doFinal(value.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not sign authentication token", exception);
        }
    }

    public record TokenClaims(String sessionId, String userId, Instant expiresAt) {}
}
