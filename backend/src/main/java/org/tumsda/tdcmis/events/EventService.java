package org.tumsda.tdcmis.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class EventService {
    private final JdbcTemplate jdbcTemplate;

    public EventService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public EventPage search(
            AppPrincipal principal,
            LocalDate from,
            LocalDate to,
            EventStatus status,
            LocalDateTime afterStartsAt,
            Long afterSequenceId,
            int limit) {
        StringBuilder sql = new StringBuilder(selectEvents()).append(" WHERE e.church_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());
        if (from != null) {
            sql.append(" AND e.starts_at >= ?");
            parameters.add(Timestamp.valueOf(from.atStartOfDay()));
        }
        if (to != null) {
            sql.append(" AND e.starts_at < ?");
            parameters.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        }
        if (status != null) {
            sql.append(" AND e.status = ?");
            parameters.add(status.name());
        }
        if (afterStartsAt != null) {
            sql.append(" AND (e.starts_at > ? OR (e.starts_at = ? AND e.sequence_id > ?))");
            Timestamp cursorTime = Timestamp.valueOf(afterStartsAt);
            parameters.add(cursorTime);
            parameters.add(cursorTime);
            parameters.add(afterSequenceId);
        }
        sql.append(" ORDER BY e.starts_at ASC, e.sequence_id ASC LIMIT ?");
        parameters.add(limit + 1);

        List<StoredEvent> rows = jdbcTemplate.query(sql.toString(), (result, row) ->
                new StoredEvent(result.getLong("sequence_id"), mapEvent(result)), parameters.toArray());

        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, limit));
        }
        StoredEvent last = hasMore ? rows.getLast() : null;
        return new EventPage(rows.stream().map(StoredEvent::event).toList(),
                last == null ? null : last.event().startsAt(), last == null ? null : last.sequenceId());
    }

    @Transactional
    public EventRecord create(AppPrincipal principal, EventRequest request, String remoteIp) {
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        EventStatus status = request.status() == null ? EventStatus.SCHEDULED : request.status();
        jdbcTemplate.update("""
                INSERT INTO church_events (id, church_id, title, description, category, starts_at, ends_at, venue,
                    status, ministry_id, created_by_user_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), request.title().trim(), nullable(request.description()),
                nullable(request.category()), Timestamp.valueOf(request.startsAt()), timestamp(request.endsAt()),
                nullable(request.venue()), status.name(), nullable(request.ministryId()),
                principal.id(), Timestamp.from(now), Timestamp.from(now));
        writeAudit(principal, "EVENT_CREATED", id, remoteIp);
        return jdbcTemplate.query(selectEvents() + " WHERE e.id = ? AND e.church_id = ?",
                (result, row) -> mapEvent(result), id, principal.churchId()).getFirst();
    }

    @Transactional
    public EventRecord update(AppPrincipal principal, String id, EventRequest request, String remoteIp) {
        EventStatus status = request.status() == null ? EventStatus.SCHEDULED : request.status();
        Instant updatedAt = Instant.now();
        int updated = jdbcTemplate.update("""
                UPDATE church_events
                SET title = ?, description = ?, category = ?, starts_at = ?, ends_at = ?, venue = ?, status = ?, ministry_id = ?, updated_at = ?
                WHERE id = ? AND church_id = ?
                """, request.title().trim(), nullable(request.description()), nullable(request.category()),
                Timestamp.valueOf(request.startsAt()), timestamp(request.endsAt()), nullable(request.venue()),
                status.name(), nullable(request.ministryId()), Timestamp.from(updatedAt), id, principal.churchId());
        if (updated == 0) {
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM church_events WHERE id = ? AND church_id = ?",
                    Integer.class, id, principal.churchId());
            if (exists == null || exists == 0) {
                throw new ResponseStatusException(NOT_FOUND, "Event not found");
            }
        }
        writeAudit(principal, "EVENT_UPDATED", id, remoteIp);
        List<EventRecord> events = jdbcTemplate.query(selectEvents() + " WHERE e.id = ? AND e.church_id = ?",
                (result, row) -> mapEvent(result), id, principal.churchId());
        return events.getFirst();
    }

    @Transactional
    public EventRecord cancel(AppPrincipal principal, String id, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE church_events SET status = 'CANCELLED', updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND church_id = ? AND status NOT IN ('CANCELLED', 'COMPLETED')
                """, id, principal.churchId());
        if (updated == 0) {
            List<EventStatus> current = jdbcTemplate.query("SELECT status FROM church_events WHERE id = ? AND church_id = ?",
                    (result, row) -> EventStatus.valueOf(result.getString("status")), id, principal.churchId());
            if (current.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Event not found");
            throw new ResponseStatusException(CONFLICT,
                    current.getFirst() == EventStatus.COMPLETED ? "Completed events cannot be cancelled" : "Event is already cancelled");
        }
        writeAudit(principal, "EVENT_CANCELLED", id, remoteIp);
        return jdbcTemplate.query(selectEvents() + " WHERE e.id = ? AND e.church_id = ?",
                (result, row) -> mapEvent(result), id, principal.churchId()).getFirst();
    }

    private String selectEvents() {
        return """
                SELECT e.sequence_id, e.id, e.title, e.description, e.category, e.starts_at, e.ends_at,
                       e.venue, e.status, e.ministry_id, u.name AS ministry_name, u.color_token AS ministry_color,
                       e.created_at, e.updated_at
                FROM church_events e
                LEFT JOIN org_units u ON u.church_id = e.church_id AND u.id = e.ministry_id
                """;
    }

    private EventRecord mapEvent(ResultSet result) throws SQLException {
        Timestamp endsAt = result.getTimestamp("ends_at");
        return new EventRecord(
                result.getString("id"), result.getString("title"), result.getString("description"),
                result.getString("category"), result.getTimestamp("starts_at").toLocalDateTime(),
                endsAt == null ? null : endsAt.toLocalDateTime(), result.getString("venue"),
                EventStatus.valueOf(result.getString("status")), result.getTimestamp("created_at").toInstant(),
                result.getTimestamp("updated_at").toInstant(),
                result.getString("ministry_id"), result.getString("ministry_name"), result.getString("ministry_color"));
    }

    private Timestamp timestamp(LocalDateTime value) {
        return value == null ? null : Timestamp.valueOf(value);
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void writeAudit(AppPrincipal principal, String action, String eventId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, 'EVENT', ?, ?)
                """, principal.churchId(), principal.id(), action, eventId, remoteIp);
    }

    private record StoredEvent(long sequenceId, EventRecord event) {
    }

    public record EventRequest(
            String title,
            String description,
            String category,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            String venue,
            EventStatus status,
            String ministryId) {
        public EventRequest(String title, String description, String category, LocalDateTime startsAt,
                            LocalDateTime endsAt, String venue, EventStatus status) {
            this(title, description, category, startsAt, endsAt, venue, status, null);
        }
    }

    public record EventRecord(
            String id,
            String title,
            String description,
            String category,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            String venue,
            EventStatus status,
            Instant createdAt,
            Instant updatedAt,
            String ministryId,
            String ministryName,
            String ministryColor) {
        public EventRecord(String id, String title, String description, String category, LocalDateTime startsAt,
                           LocalDateTime endsAt, String venue, EventStatus status, Instant createdAt, Instant updatedAt) {
            this(id, title, description, category, startsAt, endsAt, venue, status, createdAt, updatedAt, null, null, null);
        }
    }

    public record EventPage(List<EventRecord> events, LocalDateTime nextStartsAt, Long nextSequenceId) {
    }
}