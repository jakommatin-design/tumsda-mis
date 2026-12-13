package org.tumsda.tdcmis.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class LoginAttemptService {
    private final JdbcTemplate jdbcTemplate;

    public LoginAttemptService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public String key(String username, String remoteAddress) {
        String identity = username.trim().toLowerCase(Locale.ROOT) + "\n" + remoteAddress;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public boolean isBlocked(String attemptKey) {
        Boolean blocked = jdbcTemplate.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM auth_login_attempts
                    WHERE attempt_key = ? AND blocked_until > CURRENT_TIMESTAMP
                )
                """, Boolean.class, attemptKey);
        return Boolean.TRUE.equals(blocked);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String attemptKey) {
        jdbcTemplate.update("""
                INSERT INTO auth_login_attempts (attempt_key, failure_count, window_started_at, updated_at)
                VALUES (?, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON DUPLICATE KEY UPDATE
                    blocked_until = CASE
                        WHEN window_started_at < DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 15 MINUTE) THEN NULL
                        WHEN failure_count >= 4 THEN DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 15 MINUTE)
                        ELSE blocked_until
                    END,
                    failure_count = CASE
                        WHEN window_started_at < DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 15 MINUTE) THEN 1
                        ELSE failure_count + 1
                    END,
                    window_started_at = CASE
                        WHEN window_started_at < DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 15 MINUTE) THEN CURRENT_TIMESTAMP
                        ELSE window_started_at
                    END,
                    updated_at = CURRENT_TIMESTAMP
                """, attemptKey);
    }

    public void clear(String attemptKey) {
        jdbcTemplate.update("""
                UPDATE auth_login_attempts
                SET failure_count = 0, blocked_until = NULL,
                    window_started_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE attempt_key = ?
                """, attemptKey);
    }
}
