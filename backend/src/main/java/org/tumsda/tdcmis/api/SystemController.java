package org.tumsda.tdcmis.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class SystemController {
    private final ObjectProvider<DataSource> dataSources;
    private final ObjectProvider<JdbcTemplate> jdbcTemplates;

    public SystemController(ObjectProvider<DataSource> dataSources, ObjectProvider<JdbcTemplate> jdbcTemplates) {
        this.dataSources = dataSources;
        this.jdbcTemplates = jdbcTemplates;
    }

    @GetMapping("/health")
    public ApiHealth health() {
        DataSource dataSource = dataSources.getIfAvailable();
        if (dataSource == null) {
            return new ApiHealth("UP", "tumsda-mis-api", "NOT_CONFIGURED");
        }
        try (var connection = dataSource.getConnection()) {
            return new ApiHealth("UP", "tumsda-mis-api", "CONNECTED");
        } catch (SQLException exception) {
            return new ApiHealth("UP", "tumsda-mis-api", "UNAVAILABLE");
        }
    }

    @GetMapping("/system/backup-status")
    @PreAuthorize("hasAuthority('users.manage')")
    public BackupStatus backupStatus(@AuthenticationPrincipal AppPrincipal principal) {
        ApiHealth health = health();
        JdbcTemplate jdbc = jdbcTemplates.getIfAvailable();
        if (jdbc == null || !"CONNECTED".equals(health.databaseStatus())) {
            return new BackupStatus(health.databaseStatus(), "Unknown", 0L, 0L, null, Instant.now(),
                    "Database unavailable; verify MySQL service and daily mysqldump schedule.");
        }
        List<String> versions = jdbc.query(
                "SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank DESC LIMIT 1",
                (rs, i) -> rs.getString("version"));
        String schemaVersion = versions.isEmpty() ? "0" : versions.getFirst();
        Long memberCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE", Long.class, principal.churchId());
        Long contributionCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM contributions WHERE church_id = ?", Long.class, principal.churchId());
        List<Instant> lastAudit = jdbc.query(
                "SELECT MAX(created_at) AS last_at FROM audit_logs WHERE church_id = ?",
                (rs, i) -> {
                    Timestamp ts = rs.getTimestamp("last_at");
                    return ts == null ? null : ts.toInstant();
                }, principal.churchId());
        return new BackupStatus(
                health.databaseStatus(),
                "V" + schemaVersion,
                memberCount == null ? 0L : memberCount,
                contributionCount == null ? 0L : contributionCount,
                lastAudit.isEmpty() ? null : lastAudit.getFirst(),
                Instant.now(),
                "Automated MySQL InnoDB transaction logging active. Run daily mysqldump export before church updates.");
    }

    public record ApiHealth(String status, String service, String databaseStatus) {
    }

    public record BackupStatus(
            String databaseStatus,
            String schemaVersion,
            long activeMembers,
            long totalContributions,
            Instant lastActivityAt,
            Instant checkedAt,
            String guidance) {
    }
}