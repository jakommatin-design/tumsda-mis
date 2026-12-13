package org.tumsda.tdcmis.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class AuthService {
    private static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(30);
    private static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(30);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final List<String> INITIAL_ADMIN_PERMISSIONS = List.of(
            "members.read", "members.write", "users.manage", "audit.read",
            "giving.read", "giving.write", "giving.reverse", "events.read", "events.write",
            "finance.read", "finance.write", "finance.post", "expenses.read", "expenses.write",
            "expenses.approve", "expenses.pay", "attendance.read", "attendance.write",
            "assets.read", "assets.write", "ministries.read", "ministries.write", "reports.read",
            "cms.read", "cms.write", "cms.publish", "documents.read", "documents.write");

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final JwtTokenService jwtTokenService;
    private final LoginAttemptService loginAttemptService;
    private final String setupToken;

    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            JwtTokenService jwtTokenService,
            LoginAttemptService loginAttemptService,
            @Value("${tumsda.setup-token:}") String setupToken) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.jwtTokenService = jwtTokenService;
        this.loginAttemptService = loginAttemptService;
        this.setupToken = setupToken;
    }

    @Transactional
    public AuthResponse bootstrap(BootstrapRequest request) {
        if (setupToken.length() < 32) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Initial setup is not enabled");
        }
        if (!MessageDigest.isEqual(setupToken.getBytes(StandardCharsets.UTF_8), request.setupToken().getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid setup token");
        }

        jdbcTemplate.queryForObject("SELECT id FROM system_state WHERE id = 1 FOR UPDATE", Integer.class);
        Integer userCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_users", Integer.class);
        if (userCount != null && userCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Initial administrator has already been created");
        }

        String churchId = UUID.randomUUID().toString();
        String userId = UUID.randomUUID().toString();
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        jdbcTemplate.update("INSERT INTO churches (id, code, name) VALUES (?, ?, ?)",
                churchId, request.churchCode().trim(), request.churchName().trim());
        jdbcTemplate.update("""
                INSERT INTO app_users (id, church_id, username, display_name, password_hash, roles_json, permissions_json)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                userId, churchId, username, request.displayName().trim(), passwordEncoder.encode(request.password()),
                toJson(List.of("ADMIN")), toJson(INITIAL_ADMIN_PERMISSIONS));
        writeAudit(churchId, userId, "INITIAL_ADMIN_CREATED", "USER", userId);
        return createSession(userId, churchId, username, request.displayName().trim(),
                List.of("ADMIN"), INITIAL_ADMIN_PERMISSIONS);
    }

    @Transactional
    public AuthResponse login(LoginRequest request, String remoteAddress) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        String attemptKey = loginAttemptService.key(username, remoteAddress);
        if (loginAttemptService.isBlocked(attemptKey)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in attempts; try again later");
        }
        List<UserRow> users = jdbcTemplate.query("""
                SELECT id, church_id, username, display_name, password_hash, roles_json, permissions_json
                FROM app_users WHERE username = ? AND active = TRUE
                """, (result, row) -> new UserRow(
                result.getString("id"), result.getString("church_id"), result.getString("username"),
                result.getString("display_name"), result.getString("password_hash"),
                result.getString("roles_json"), result.getString("permissions_json")), username);
        if (users.isEmpty() || !passwordEncoder.matches(request.password(), users.getFirst().passwordHash())) {
            loginAttemptService.recordFailure(attemptKey);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        loginAttemptService.clear(attemptKey);
        UserRow user = users.getFirst();
        List<String> roles = fromJson(user.rolesJson());
        List<String> permissions = fromJson(user.permissionsJson());
        writeAudit(user.churchId(), user.id(), "USER_LOGIN", "USER", user.id());
        return createSession(user.id(), user.churchId(), user.username(), user.displayName(), roles, permissions);
    }

    public AuthStatus status() {
        Integer userCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_users", Integer.class);
        return new AuthStatus(userCount == null || userCount == 0, setupToken.length() >= 32);
    }

    public AppPrincipal authenticate(String token) {
        JwtTokenService.TokenClaims claims = jwtTokenService.verify(token);
        if (claims == null) return null;
        List<UserRow> users = jdbcTemplate.query("""
                SELECT u.id, u.church_id, u.username, u.display_name, u.password_hash, u.roles_json, u.permissions_json
                FROM auth_sessions s JOIN app_users u ON u.id = s.user_id
                WHERE s.id = ? AND s.user_id = ? AND s.token_hash = ? AND s.revoked_at IS NULL
                  AND s.expires_at > CURRENT_TIMESTAMP AND u.active = TRUE
                """, (result, row) -> new UserRow(
                result.getString("id"), result.getString("church_id"), result.getString("username"),
                result.getString("display_name"), result.getString("password_hash"),
                result.getString("roles_json"), result.getString("permissions_json")),
                claims.sessionId(), claims.userId(), hashToken(token));
        if (users.isEmpty()) {
            return null;
        }
        UserRow user = users.getFirst();
        return new AppPrincipal(user.id(), user.churchId(), user.username(), user.displayName(), authorities(
                fromJson(user.rolesJson()), fromJson(user.permissionsJson())));
    }

    @Transactional
    public void logout(AppPrincipal principal, String token) {
        JwtTokenService.TokenClaims claims = jwtTokenService.verify(token);
        if (claims == null || !claims.userId().equals(principal.id())) return;
        jdbcTemplate.update("""
                UPDATE auth_refresh_tokens SET revoked_at = CURRENT_TIMESTAMP
                WHERE session_id = ? AND revoked_at IS NULL
                """, claims.sessionId());
        int revoked = jdbcTemplate.update("""
                UPDATE auth_sessions SET revoked_at = CURRENT_TIMESTAMP
                WHERE id = ? AND user_id = ? AND token_hash = ? AND revoked_at IS NULL
                """, claims.sessionId(), principal.id(), hashToken(token));
        if (revoked > 0) {
            writeAudit(principal.churchId(), principal.id(), "USER_LOGOUT", "USER", principal.id());
        }
    }

    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank() || rawRefreshToken.length() > 256) {
            throw invalidRefreshToken();
        }
        List<RefreshRow> rows = jdbcTemplate.query("""
                SELECT rt.id AS refresh_id, rt.session_id, rt.consumed_at, rt.revoked_at AS token_revoked_at,
                       s.user_id, s.refresh_expires_at, s.revoked_at AS session_revoked_at,
                       u.church_id, u.username, u.display_name, u.roles_json, u.permissions_json
                FROM auth_refresh_tokens rt
                JOIN auth_sessions s ON s.id = rt.session_id
                JOIN app_users u ON u.id = s.user_id
                WHERE rt.token_hash = ? AND u.active = TRUE
                FOR UPDATE
                """, (result, row) -> new RefreshRow(
                result.getString("refresh_id"), result.getString("session_id"), result.getString("user_id"),
                result.getString("church_id"), result.getString("username"), result.getString("display_name"),
                result.getString("roles_json"), result.getString("permissions_json"),
                result.getTimestamp("consumed_at"), result.getTimestamp("token_revoked_at"),
                result.getTimestamp("session_revoked_at"), result.getTimestamp("refresh_expires_at")),
                hashToken(rawRefreshToken));
        if (rows.isEmpty()) throw invalidRefreshToken();
        RefreshRow session = rows.getFirst();
        if (session.consumedAt() != null || session.tokenRevokedAt() != null || session.sessionRevokedAt() != null
                || session.refreshExpiresAt() == null || !session.refreshExpiresAt().toInstant().isAfter(Instant.now())) {
            throw invalidRefreshToken();
        }

        Instant accessExpiresAt = Instant.now().plus(ACCESS_TOKEN_LIFETIME);
        String accessToken = issueAccessToken(session.sessionId(), session.userId(), accessExpiresAt);
        String refreshToken = generateRefreshToken();
        int updated = jdbcTemplate.update("""
                UPDATE auth_sessions SET token_hash = ?, expires_at = ?
                WHERE id = ? AND revoked_at IS NULL AND refresh_expires_at > CURRENT_TIMESTAMP
                """, hashToken(accessToken), Timestamp.from(accessExpiresAt), session.sessionId());
        if (updated != 1) throw invalidRefreshToken();
        int consumed = jdbcTemplate.update("""
                UPDATE auth_refresh_tokens SET consumed_at = CURRENT_TIMESTAMP
                WHERE id = ? AND consumed_at IS NULL AND revoked_at IS NULL
                """, session.refreshId());
        if (consumed != 1) throw invalidRefreshToken();
        jdbcTemplate.update("""
                INSERT INTO auth_refresh_tokens (id, session_id, token_hash, expires_at)
                VALUES (?, ?, ?, ?)
                """, UUID.randomUUID().toString(), session.sessionId(), hashToken(refreshToken), session.refreshExpiresAt());
        return new AuthResponse(session.userId(), session.churchId(), session.username(), session.displayName(),
                fromJson(session.rolesJson()), fromJson(session.permissionsJson()), accessToken, refreshToken,
                "Bearer", accessExpiresAt, session.refreshExpiresAt().toInstant());
    }

    private AuthResponse createSession(
            String userId,
            String churchId,
            String username,
            String displayName,
            List<String> roles,
            List<String> permissions) {
        String sessionId = UUID.randomUUID().toString();
        String refreshToken = generateRefreshToken();
        Instant expiresAt = Instant.now().plus(ACCESS_TOKEN_LIFETIME);
        Instant refreshExpiresAt = Instant.now().plus(REFRESH_TOKEN_LIFETIME);
        String accessToken = issueAccessToken(sessionId, userId, expiresAt);
        jdbcTemplate.update("""
                INSERT INTO auth_sessions (id, user_id, token_hash, expires_at, refresh_expires_at)
                VALUES (?, ?, ?, ?, ?)
                """, sessionId, userId, hashToken(accessToken), Timestamp.from(expiresAt), Timestamp.from(refreshExpiresAt));
        jdbcTemplate.update("""
                INSERT INTO auth_refresh_tokens (id, session_id, token_hash, expires_at)
                VALUES (?, ?, ?, ?)
                """, UUID.randomUUID().toString(), sessionId, hashToken(refreshToken), Timestamp.from(refreshExpiresAt));
        return new AuthResponse(userId, churchId, username, displayName, roles, permissions,
                accessToken, refreshToken, "Bearer", expiresAt, refreshExpiresAt);
    }

    private String issueAccessToken(String sessionId, String userId, Instant expiresAt) {
        return jwtTokenService.issue(sessionId, userId, expiresAt);
    }

    private String generateRefreshToken() {
        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
    }

    private ResponseStatusException invalidRefreshToken() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid or expired");
    }

    private void writeAudit(String churchId, String actorId, String action, String entityType, String entityId) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id)
                VALUES (?, ?, ?, ?, ?)
                """, churchId, actorId, action, entityType, entityId);
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize account permissions", exception);
        }
    }

    private List<String> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            throw new IllegalStateException("Stored account permissions are invalid", exception);
        }
    }

    private List<GrantedAuthority> authorities(List<String> roles, List<String> permissions) {
        LinkedHashSet<GrantedAuthority> authorities = new LinkedHashSet<>();
        roles.stream().filter(role -> role.matches("[A-Za-z0-9_-]{1,80}"))
                .map(role -> new SimpleGrantedAuthority(role.startsWith("ROLE_") ? role : "ROLE_" + role))
                .forEach(authorities::add);
        permissions.stream().filter(permission -> permission.matches("[a-z][a-z0-9._-]{0,79}"))
                .map(SimpleGrantedAuthority::new).forEach(authorities::add);
        return new ArrayList<>(authorities);
    }

    private String hashToken(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record UserRow(
            String id,
            String churchId,
            String username,
            String displayName,
            String passwordHash,
            String rolesJson,
            String permissionsJson) {
    }

    private record RefreshRow(
            String refreshId,
            String sessionId,
            String userId,
            String churchId,
            String username,
            String displayName,
            String rolesJson,
            String permissionsJson,
            Timestamp consumedAt,
            Timestamp tokenRevokedAt,
            Timestamp sessionRevokedAt,
            Timestamp refreshExpiresAt) {
    }

    public record BootstrapRequest(
            String setupToken,
            String churchCode,
            String churchName,
            String username,
            String displayName,
            String password) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record RefreshRequest(String refreshToken) {
    }

    public record AuthStatus(boolean setupRequired, boolean setupEnabled) {
    }

    public record AuthResponse(
            String userId,
            String churchId,
            String username,
            String displayName,
            List<String> roles,
            List<String> permissions,
            String accessToken,
            String refreshToken,
            String tokenType,
            Instant expiresAt,
            Instant refreshExpiresAt) {
    }
}