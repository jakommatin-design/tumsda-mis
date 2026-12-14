package org.tumsda.tdcmis.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class UserAdministrationService {
    private static final Set<String> ALLOWED_PERMISSIONS = Set.of(
            "members.read", "members.write", "users.manage", "audit.read",
            "giving.read", "giving.write", "giving.reverse", "events.read", "events.write",
            "finance.read", "finance.write", "finance.post", "expenses.read", "expenses.write",
            "expenses.approve", "expenses.pay", "attendance.read", "attendance.write",
            "assets.read", "assets.write", "ministries.read", "ministries.write", "reports.read",
            "cms.read", "cms.write", "cms.publish", "documents.read", "documents.write");

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;

    public UserAdministrationService(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
    }

    public List<UserResponse> list(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT id, username, display_name, permissions_json, active, created_at, person_id, ministry_scope_only, email
                FROM app_users WHERE church_id = ? ORDER BY username
                """, (result, row) -> new UserResponse(
                result.getString("id"), result.getString("username"), result.getString("display_name"),
                readPermissions(result.getString("permissions_json")), result.getBoolean("active"),
                result.getTimestamp("created_at").toInstant(),
                result.getString("person_id"), result.getBoolean("ministry_scope_only"), result.getString("email")), principal.churchId());
    }

    @Transactional
    public UserResponse create(AppPrincipal principal, CreateUserRequest request, String remoteIp) {
        List<String> permissions = validatePermissions(request.permissions());
        String userId = UUID.randomUUID().toString();
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        String personId = nullable(request.personId());
        try {
            jdbcTemplate.update("""
                    INSERT INTO app_users (id, church_id, username, display_name, password_hash, roles_json, permissions_json, person_id, ministry_scope_only, email)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, userId, principal.churchId(), username, request.displayName().trim(),
                    passwordEncoder.encode(request.password()), toJson(List.of(roleFor(permissions))), toJson(permissions),
                    personId, request.ministryScopeOnly(), nullable(request.email()));
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already in use");
        }
        writeAudit(principal, "USER_CREATED", userId, remoteIp);
        return findUser(principal.churchId(), userId);
    }

    @Transactional
    public UserResponse update(AppPrincipal principal, String userId, UpdateUserRequest request, String remoteIp) {
        List<String> permissions = validatePermissions(request.permissions());
        jdbcTemplate.queryForObject("SELECT id FROM system_state WHERE id = 1 FOR UPDATE", Integer.class);
        UserResponse current = findUser(principal.churchId(), userId);
        if (current.permissions().contains("users.manage")
                && (!request.active() || !permissions.contains("users.manage"))) {
            Integer managers = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM app_users
                    WHERE church_id = ? AND active = TRUE AND JSON_CONTAINS(permissions_json, JSON_QUOTE('users.manage'))
                    """, Integer.class, principal.churchId());
            if (managers != null && managers <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "At least one active user must retain users.manage");
            }
        }

        String personId = nullable(request.personId());
        String email = nullable(request.email());
        try {
            if (request.password() == null || request.password().isBlank()) {
                jdbcTemplate.update("""
                        UPDATE app_users SET display_name = ?, roles_json = ?, permissions_json = ?, active = ?,
                            person_id = ?, ministry_scope_only = ?, email = ?
                        WHERE id = ? AND church_id = ?
                        """, request.displayName().trim(), toJson(List.of(roleFor(permissions))), toJson(permissions),
                        request.active(), personId, request.ministryScopeOnly(), email, userId, principal.churchId());
            } else {
                jdbcTemplate.update("""
                        UPDATE app_users SET display_name = ?, password_hash = ?, roles_json = ?, permissions_json = ?,
                            active = ?, person_id = ?, ministry_scope_only = ?, email = ?
                        WHERE id = ? AND church_id = ?
                        """, request.displayName().trim(), passwordEncoder.encode(request.password()),
                        toJson(List.of(roleFor(permissions))), toJson(permissions), request.active(),
                        personId, request.ministryScopeOnly(), email, userId, principal.churchId());
            }
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User details conflict with another account");
        }
        jdbcTemplate.update("UPDATE auth_sessions SET revoked_at = CURRENT_TIMESTAMP WHERE user_id = ? AND revoked_at IS NULL", userId);
        jdbcTemplate.update("""
                UPDATE auth_refresh_tokens SET revoked_at = CURRENT_TIMESTAMP
                WHERE session_id IN (SELECT id FROM auth_sessions WHERE user_id = ?) AND revoked_at IS NULL
                """, userId);
        writeAudit(principal, request.active() ? "USER_UPDATED" : "USER_DISABLED", userId, remoteIp);
        return findUser(principal.churchId(), userId);
    }

    private UserResponse findUser(String churchId, String userId) {
        List<UserResponse> users = jdbcTemplate.query("""
                SELECT id, username, display_name, permissions_json, active, created_at, person_id, ministry_scope_only, email
                FROM app_users WHERE id = ? AND church_id = ?
                """, (result, row) -> new UserResponse(
                result.getString("id"), result.getString("username"), result.getString("display_name"),
                readPermissions(result.getString("permissions_json")), result.getBoolean("active"),
                result.getTimestamp("created_at").toInstant(),
                result.getString("person_id"), result.getBoolean("ministry_scope_only"), result.getString("email")), userId, churchId);
        if (users.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        return users.getFirst();
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<String> validatePermissions(List<String> permissions) {
        List<String> normalized = permissions == null ? List.of() : permissions.stream().distinct().toList();
        if (!ALLOWED_PERMISSIONS.containsAll(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more permissions are not supported");
        }
        return normalized;
    }

    private String roleFor(List<String> permissions) {
        return permissions.contains("users.manage") ? "ADMIN" : "USER";
    }

    private void writeAudit(AppPrincipal principal, String action, String userId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, 'USER', ?, ?)
                """, principal.churchId(), principal.id(), action, userId, remoteIp);
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize permissions", exception);
        }
    }

    private List<String> readPermissions(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            throw new IllegalStateException("Stored user permissions are invalid", exception);
        }
    }

    public record CreateUserRequest(String username, String displayName, String password, List<String> permissions,
                                    String personId, boolean ministryScopeOnly, String email) {
        public CreateUserRequest(String username, String displayName, String password, List<String> permissions) {
            this(username, displayName, password, permissions, null, false, null);
        }
        public CreateUserRequest(String username, String displayName, String password, List<String> permissions,
                                 String personId, boolean ministryScopeOnly) {
            this(username, displayName, password, permissions, personId, ministryScopeOnly, null);
        }
    }

    public record UpdateUserRequest(String displayName, String password, List<String> permissions, boolean active,
                                    String personId, boolean ministryScopeOnly, String email) {
        public UpdateUserRequest(String displayName, String password, List<String> permissions, boolean active) {
            this(displayName, password, permissions, active, null, false, null);
        }
        public UpdateUserRequest(String displayName, String password, List<String> permissions, boolean active,
                                 String personId, boolean ministryScopeOnly) {
            this(displayName, password, permissions, active, personId, ministryScopeOnly, null);
        }
    }

    public record UserResponse(
            String id,
            String username,
            String displayName,
            List<String> permissions,
            boolean active,
            Instant createdAt,
            String personId,
            boolean ministryScopeOnly,
            String email) {
        public UserResponse(String id, String username, String displayName, List<String> permissions, boolean active, Instant createdAt) {
            this(id, username, displayName, permissions, active, createdAt, null, false, null);
        }
        public UserResponse(String id, String username, String displayName, List<String> permissions, boolean active,
                            Instant createdAt, String personId, boolean ministryScopeOnly) {
            this(id, username, displayName, permissions, active, createdAt, personId, ministryScopeOnly, null);
        }
    }
}