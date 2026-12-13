package org.tumsda.tdcmis.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class PeriodControlService {
    private final JdbcTemplate jdbcTemplate;

    public PeriodControlService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void assertOpenPeriod(String churchId, LocalDate entryDate) {
        if (entryDate == null) return;
        List<ClosedPeriod> closed = jdbcTemplate.query("""
                SELECT label, period_start, period_end
                FROM accounting_period_closes
                WHERE church_id = ? AND reopened_at IS NULL AND period_start <= ? AND period_end >= ?
                ORDER BY period_start DESC LIMIT 1
                """, (rs, row) -> new ClosedPeriod(
                rs.getString("label"),
                rs.getDate("period_start").toLocalDate(),
                rs.getDate("period_end").toLocalDate()
        ), churchId, Date.valueOf(entryDate), Date.valueOf(entryDate));
        if (!closed.isEmpty()) {
            ClosedPeriod hit = closed.getFirst();
            throw new ResponseStatusException(CONFLICT,
                    "Accounting period '" + hit.label() + "' (" + hit.start() + " to " + hit.end()
                            + ") is closed. Reopen the period or use a date in an open period.");
        }
    }

    public List<PeriodCloseRecord> listCloses(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT p.id, p.label, p.period_start, p.period_end, p.notes,
                       closer.display_name AS closed_by_name, p.created_at,
                       p.reopened_at, reopener.display_name AS reopened_by_name
                FROM accounting_period_closes p
                LEFT JOIN app_users closer ON closer.church_id = p.church_id AND closer.id = p.closed_by_user_id
                LEFT JOIN app_users reopener ON reopener.church_id = p.church_id AND reopener.id = p.reopened_by_user_id
                WHERE p.church_id = ?
                ORDER BY p.period_start DESC, p.created_at DESC
                LIMIT 100
                """, (rs, row) -> new PeriodCloseRecord(
                rs.getString("id"),
                rs.getString("label"),
                rs.getDate("period_start").toLocalDate(),
                rs.getDate("period_end").toLocalDate(),
                rs.getString("notes"),
                rs.getString("closed_by_name"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("reopened_at") == null ? null : rs.getTimestamp("reopened_at").toInstant(),
                rs.getString("reopened_by_name")
        ), principal.churchId());
    }

    @Transactional
    public PeriodCloseRecord closePeriod(AppPrincipal principal, ClosePeriodRequest request, String remoteIp) {
        if (request.periodStart().isAfter(request.periodEnd())) {
            throw new ResponseStatusException(BAD_REQUEST, "Period start date cannot be after end date");
        }
        Integer overlapping = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM accounting_period_closes
                WHERE church_id = ? AND reopened_at IS NULL
                  AND period_start <= ? AND period_end >= ?
                """, Integer.class, principal.churchId(), Date.valueOf(request.periodEnd()), Date.valueOf(request.periodStart()));
        if (overlapping != null && overlapping > 0) {
            throw new ResponseStatusException(CONFLICT, "An overlapping closed period already exists");
        }
        String id = UUID.randomUUID().toString();
        String label = request.label() == null || request.label().isBlank()
                ? request.periodStart() + " to " + request.periodEnd()
                : request.label().trim();
        jdbcTemplate.update("""
                INSERT INTO accounting_period_closes
                    (id, church_id, label, period_start, period_end, notes, closed_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), label, Date.valueOf(request.periodStart()),
                Date.valueOf(request.periodEnd()), nullable(request.notes()), principal.id());
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'PERIOD_CLOSED', 'ACCOUNTING_PERIOD', ?, ?)
                """, principal.churchId(), principal.id(), id, remoteIp);
        return listCloses(principal).stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Closed period not saved"));
    }

    @Transactional
    public PeriodCloseRecord reopenPeriod(AppPrincipal principal, String id, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE accounting_period_closes
                SET reopened_at = CURRENT_TIMESTAMP, reopened_by_user_id = ?
                WHERE id = ? AND church_id = ? AND reopened_at IS NULL
                """, principal.id(), id, principal.churchId());
        if (updated == 0) {
            List<PeriodCloseRecord> existing = listCloses(principal).stream().filter(item -> item.id().equals(id)).toList();
            if (existing.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Period close record not found");
            throw new ResponseStatusException(CONFLICT, "This period is already reopened");
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'PERIOD_REOPENED', 'ACCOUNTING_PERIOD', ?, ?)
                """, principal.churchId(), principal.id(), id, remoteIp);
        return listCloses(principal).stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record ClosedPeriod(String label, LocalDate start, LocalDate end) { }

    public record ClosePeriodRequest(String label, LocalDate periodStart, LocalDate periodEnd, String notes) { }

    public record PeriodCloseRecord(
            String id,
            String label,
            LocalDate periodStart,
            LocalDate periodEnd,
            String notes,
            String closedByName,
            Instant createdAt,
            Instant reopenedAt,
            String reopenedByName
    ) { }
}
