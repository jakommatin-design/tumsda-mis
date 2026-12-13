package org.tumsda.tdcmis.audit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class AuditService {
    private final JdbcTemplate jdbcTemplate;

    public AuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AuditPage search(AppPrincipal principal, String action, String entityType, Long beforeId, int limit) {
        return search(principal, action, entityType, null, null, null, null, beforeId, limit);
    }

    public AuditPage search(
            AppPrincipal principal,
            String action,
            String entityType,
            String actorQuery,
            String entityId,
            LocalDate from,
            LocalDate to,
            Long beforeId,
            int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.id, actor.display_name AS actor_display_name, a.action, a.entity_type,
                       a.entity_id, a.sensitive_access, a.reason, a.created_at
                FROM audit_logs a
                LEFT JOIN app_users actor ON actor.id = a.actor_user_id AND actor.church_id = a.church_id
                WHERE a.church_id = ?
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());

        if (action != null && !action.isBlank()) {
            sql.append(" AND a.action = ?");
            parameters.add(action.trim());
        }
        if (entityType != null && !entityType.isBlank()) {
            sql.append(" AND a.entity_type = ?");
            parameters.add(entityType.trim());
        }
        if (actorQuery != null && !actorQuery.isBlank()) {
            sql.append(" AND (LOWER(COALESCE(actor.display_name, '')) LIKE ? OR LOWER(COALESCE(actor.username, '')) LIKE ?)");
            String pattern = "%" + actorQuery.trim().toLowerCase() + "%";
            parameters.add(pattern);
            parameters.add(pattern);
        }
        if (entityId != null && !entityId.isBlank()) {
            sql.append(" AND a.entity_id LIKE ?");
            parameters.add("%" + entityId.trim() + "%");
        }
        if (from != null) {
            sql.append(" AND a.created_at >= ?");
            parameters.add(Timestamp.valueOf(from.atStartOfDay()));
        }
        if (to != null) {
            sql.append(" AND a.created_at < ?");
            parameters.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        }
        if (beforeId != null) {
            sql.append(" AND a.id < ?");
            parameters.add(beforeId);
        }
        sql.append(" ORDER BY a.id DESC LIMIT ?");
        parameters.add(limit + 1);

        List<AuditEvent> events = jdbcTemplate.query(sql.toString(), (result, row) -> new AuditEvent(
                result.getLong("id"),
                result.getString("actor_display_name"),
                result.getString("action"),
                result.getString("entity_type"),
                result.getString("entity_id"),
                result.getBoolean("sensitive_access"),
                result.getTimestamp("created_at").toInstant(),
                result.getString("reason")), parameters.toArray());

        boolean hasMore = events.size() > limit;
        if (hasMore) {
            events = new ArrayList<>(events.subList(0, limit));
        }
        Long nextBeforeId = hasMore ? events.getLast().id() : null;
        return new AuditPage(events, nextBeforeId);
    }

    @Transactional
    public ClearResult clear(AppPrincipal principal, String remoteIp) {
        return clear(principal, null, remoteIp);
    }

    @Transactional
    public ClearResult clear(AppPrincipal principal, String reason, String remoteIp) {
        int deletedCount = jdbcTemplate.update("DELETE FROM audit_logs WHERE church_id = ?", principal.churchId());
        String cleanReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (cleanReason == null) {
            jdbcTemplate.update("""
                    INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, remote_ip, sensitive_access)
                    VALUES (?, ?, 'AUDIT_LOGS_CLEARED', 'AUDIT_LOG', ?, TRUE)
                    """, principal.churchId(), principal.id(), remoteIp);
        } else {
            jdbcTemplate.update("""
                    INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, remote_ip, sensitive_access, reason)
                    VALUES (?, ?, 'AUDIT_LOGS_CLEARED', 'AUDIT_LOG', ?, TRUE, ?)
                    """, principal.churchId(), principal.id(), remoteIp, cleanReason);
        }
        return new ClearResult(deletedCount);
    }

    public record AuditEvent(
            long id,
            String actorDisplayName,
            String action,
            String entityType,
            String entityId,
            boolean sensitiveAccess,
            Instant createdAt,
            String reason) {
        public AuditEvent(long id, String actorDisplayName, String action, String entityType,
                          String entityId, boolean sensitiveAccess, Instant createdAt) {
            this(id, actorDisplayName, action, entityType, entityId, sensitiveAccess, createdAt, null);
        }
    }

    public record AuditPage(List<AuditEvent> events, Long nextBeforeId) {
    }

    public record ClearResult(int deletedCount) {
    }
}