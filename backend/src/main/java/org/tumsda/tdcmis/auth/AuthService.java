package org.tumsda.tdcmis.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.members.CloudinaryPhotoService;
import org.tumsda.tdcmis.operations.CommunicationService;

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
    private final ObjectProvider<CloudinaryPhotoService> photoServices;
    private final ObjectProvider<CommunicationService> communicationServices;

    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            JwtTokenService jwtTokenService,
            LoginAttemptService loginAttemptService,
            String setupToken) {
        this(jdbcTemplate, passwordEncoder, objectMapper, jwtTokenService, loginAttemptService, setupToken, null, null);
    }

    @Autowired
    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            JwtTokenService jwtTokenService,
            LoginAttemptService loginAttemptService,
            @Value("${tumsda.setup-token:}") String setupToken,
            ObjectProvider<CloudinaryPhotoService> photoServices,
            ObjectProvider<CommunicationService> communicationServices) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.jwtTokenService = jwtTokenService;
        this.loginAttemptService = loginAttemptService;
        this.setupToken = setupToken;
        this.photoServices = photoServices;
        this.communicationServices = communicationServices;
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
                "Bearer", accessExpiresAt, session.refreshExpiresAt().toInstant(), resolveAvatarUrl(session.userId(), session.churchId()));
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
                accessToken, refreshToken, "Bearer", expiresAt, refreshExpiresAt, resolveAvatarUrl(userId, churchId));
    }

    @Transactional
    public AvatarResponse uploadAvatar(AppPrincipal principal, MultipartFile file) {
        CloudinaryPhotoService photoService = photoServices == null ? null : photoServices.getIfAvailable();
        if (photoService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cloudinary photo storage is not available");
        }
        String previousPublicId = jdbcTemplate.query(
                "SELECT avatar_public_id FROM app_users WHERE id = ? AND church_id = ?",
                rs -> rs.next() ? rs.getString("avatar_public_id") : null,
                principal.id(), principal.churchId());
        CloudinaryPhotoService.CloudinaryPhoto uploaded = photoService.uploadUserAvatar(principal.churchId(), principal.id(), file);
        jdbcTemplate.update("""
                UPDATE app_users SET avatar_public_id = ?, avatar_version = ?, avatar_format = ?
                WHERE id = ? AND church_id = ?
                """, uploaded.publicId(), uploaded.version(), uploaded.format(), principal.id(), principal.churchId());
        if (previousPublicId != null && !previousPublicId.isBlank() && !previousPublicId.equals(uploaded.publicId())) {
            try { photoService.delete(previousPublicId); } catch (Exception ignored) { }
        }
        writeAudit(principal.churchId(), principal.id(), "USER_AVATAR_UPDATED", "USER", principal.id());
        return new AvatarResponse(uploaded.url());
    }

    @Transactional
    public void removeAvatar(AppPrincipal principal) {
        CloudinaryPhotoService photoService = photoServices == null ? null : photoServices.getIfAvailable();
        String previousPublicId = jdbcTemplate.query(
                "SELECT avatar_public_id FROM app_users WHERE id = ? AND church_id = ?",
                rs -> rs.next() ? rs.getString("avatar_public_id") : null,
                principal.id(), principal.churchId());
        jdbcTemplate.update("""
                UPDATE app_users SET avatar_public_id = NULL, avatar_version = NULL, avatar_format = NULL
                WHERE id = ? AND church_id = ?
                """, principal.id(), principal.churchId());
        if (photoService != null && previousPublicId != null && !previousPublicId.isBlank()) {
            try { photoService.delete(previousPublicId); } catch (Exception ignored) { }
        }
        writeAudit(principal.churchId(), principal.id(), "USER_AVATAR_REMOVED", "USER", principal.id());
    }

    @Transactional
    public PasswordResetStatus requestPasswordReset(String identifier) {
        CommunicationService comms = communicationServices == null ? null : communicationServices.getIfAvailable();
        if (comms == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email service is not configured");
        }
        String needle = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        if (needle.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter your username or email");
        }
        List<ResetCandidate> users = jdbcTemplate.query("""
                SELECT id, church_id, username, display_name, email
                FROM app_users
                WHERE active = TRUE AND (LOWER(username) = ? OR LOWER(COALESCE(email, '')) = ?)
                LIMIT 1
                """, (rs, i) -> new ResetCandidate(
                rs.getString("id"), rs.getString("church_id"), rs.getString("username"),
                rs.getString("display_name"), rs.getString("email")
        ), needle, needle);

        if (users.isEmpty() || users.getFirst().email() == null || users.getFirst().email().isBlank()) {
            return new PasswordResetStatus("If an active account with an email matches, a reset code has been sent.");
        }
        ResetCandidate user = users.getFirst();
        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(15));
        jdbcTemplate.update("""
                INSERT INTO password_reset_tokens (id, church_id, user_id, token_hash, expires_at)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), user.churchId(), user.id(), hashToken(code), Timestamp.from(expiresAt));
        comms.sendSystemEmail(
                user.email().trim(),
                "TUMSDA MIS Password Reset Code",
                "Hello " + user.displayName() + ",\n\n"
                        + "Your TUMSDA MIS password reset code is: " + code + "\n"
                        + "This code expires in 15 minutes. If you did not request this, ignore this message.\n");
        writeAudit(user.churchId(), user.id(), "PASSWORD_RESET_REQUESTED", "USER", user.id());
        return new PasswordResetStatus("Reset code sent to the account's email address.");
    }

    @Transactional
    public PasswordResetStatus confirmPasswordReset(String identifier, String code, String newPassword) {
        String needle = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        String cleanCode = code == null ? "" : code.trim();
        if (needle.isBlank() || cleanCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username/email and reset code are required");
        }
        List<ResetCandidate> users = jdbcTemplate.query("""
                SELECT id, church_id, username, display_name, email
                FROM app_users
                WHERE active = TRUE AND (LOWER(username) = ? OR LOWER(COALESCE(email, '')) = ?)
                LIMIT 1
                """, (rs, i) -> new ResetCandidate(
                rs.getString("id"), rs.getString("church_id"), rs.getString("username"),
                rs.getString("display_name"), rs.getString("email")
        ), needle, needle);
        if (users.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset code");
        }
        ResetCandidate user = users.getFirst();
        List<String> tokenIds = jdbcTemplate.query("""
                SELECT id FROM password_reset_tokens
                WHERE church_id = ? AND user_id = ? AND token_hash = ?
                  AND used_at IS NULL AND expires_at > CURRENT_TIMESTAMP
                ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> rs.getString("id"), user.churchId(), user.id(), hashToken(cleanCode));
        if (tokenIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset code");
        }
        jdbcTemplate.update("UPDATE password_reset_tokens SET used_at = CURRENT_TIMESTAMP WHERE id = ?", tokenIds.getFirst());
        jdbcTemplate.update("UPDATE app_users SET password_hash = ? WHERE id = ? AND church_id = ?",
                passwordEncoder.encode(newPassword), user.id(), user.churchId());
        jdbcTemplate.update("UPDATE auth_sessions SET revoked_at = CURRENT_TIMESTAMP WHERE user_id = ? AND revoked_at IS NULL", user.id());
        writeAudit(user.churchId(), user.id(), "PASSWORD_RESET_COMPLETED", "USER", user.id());
        return new PasswordResetStatus("Password updated. You can now sign in.");
    }

    private String resolveAvatarUrl(String userId, String churchId) {
        CloudinaryPhotoService photoService = photoServices == null ? null : photoServices.getIfAvailable();
        if (photoService == null || !photoService.isConfigured()) return null;
        List<AvatarRow> rows = jdbcTemplate.query("""
                SELECT u.avatar_public_id, u.avatar_version, u.avatar_format,
                       p.profile_photo_public_id, p.profile_photo_version, p.profile_photo_format
                FROM app_users u
                LEFT JOIN people p ON p.church_id = u.church_id AND p.id = u.person_id
                WHERE u.id = ? AND u.church_id = ?
                """, (rs, i) -> new AvatarRow(
                rs.getString("avatar_public_id"), (Long) rs.getObject("avatar_version"), rs.getString("avatar_format"),
                rs.getString("profile_photo_public_id"), (Long) rs.getObject("profile_photo_version"), rs.getString("profile_photo_format")
        ), userId, churchId);
        if (rows.isEmpty()) return null;
        AvatarRow row = rows.getFirst();
        if (row.avatarPublicId() != null && row.avatarVersion() != null && row.avatarFormat() != null) {
            return photoService.deliveryUrl(row.avatarPublicId(), row.avatarVersion(), row.avatarFormat());
        }
        if (row.memberPublicId() != null && row.memberVersion() != null && row.memberFormat() != null) {
            return photoService.deliveryUrl(row.memberPublicId(), row.memberVersion(), row.memberFormat());
        }
        return null;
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
            Instant refreshExpiresAt,
            String avatarUrl) {
        public AuthResponse(
                String userId, String churchId, String username, String displayName,
                List<String> roles, List<String> permissions, String accessToken, String refreshToken,
                String tokenType, Instant expiresAt, Instant refreshExpiresAt) {
            this(userId, churchId, username, displayName, roles, permissions, accessToken, refreshToken,
                    tokenType, expiresAt, refreshExpiresAt, null);
        }
    }

    public record AvatarResponse(String avatarUrl) { }
    public record PasswordResetStatus(String message) { }
    private record ResetCandidate(String id, String churchId, String username, String displayName, String email) { }
    private record AvatarRow(String avatarPublicId, Long avatarVersion, String avatarFormat,
                             String memberPublicId, Long memberVersion, String memberFormat) { }
}