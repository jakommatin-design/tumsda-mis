package org.tumsda.tdcmis.api;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.tumsda.tdcmis.audit.AuditService;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EngagementPhase5Test {

    @Test
    void auditClearWithReasonPersistsReasonInSurvivingEntry() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(eq("DELETE FROM audit_logs WHERE church_id = ?"), eq("church-1"))).thenReturn(5);
        AuditService service = new AuditService(jdbc);
        AppPrincipal principal = new AppPrincipal("admin-1", "church-1", "admin", "Administrator", List.of());

        AuditService.ClearResult result = service.clear(principal, "Annual retention archive", "127.0.0.1");

        assertEquals(5, result.deletedCount());
        verify(jdbc).update(contains("AUDIT_LOGS_CLEARED"), eq("church-1"), eq("admin-1"), eq("127.0.0.1"), eq("Annual retention archive"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void treasurerDashboardReturnsEmptyStateWhenNoDataExists() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("default_currency"), any(RowMapper.class), eq("church-1"))).thenReturn(List.of("KES"));
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), any())).thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any())).thenReturn(0L);
        when(jdbc.query(contains("budget_lines"), any(RowMapper.class), any(), any(), any())).thenReturn(List.of());

        EngagementService service = new EngagementService(jdbc);
        AppPrincipal principal = new AppPrincipal("u1", "church-1", "treasurer", "Treasurer", List.of());

        EngagementService.DashboardResponse response = service.dashboard(
                principal,
                EngagementService.DashboardRole.TREASURER,
                Set.of("finance.read", "expenses.read", "expenses.approve"));

        assertEquals(EngagementService.DashboardRole.TREASURER, response.activeRole());
        assertEquals("KES", response.currency());
        assertFalse(response.cards().isEmpty());
        for (EngagementService.DashboardCard card : response.cards()) {
            assertNotNull(card.metric());
            assertNotNull(card.period());
            assertNotNull(card.emptyState());
        }
        assertTrue(response.cards().stream().anyMatch((c) -> c.value() == null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void notificationsIncludeApprovalsExpiringTermsBirthdaysAndMissingAttendance() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(contains("expenses"), eq(Long.class), any())).thenReturn(2L);
        when(jdbc.queryForObject(contains("journal_entries"), eq(Long.class), any())).thenReturn(0L);

        when(jdbc.query(contains("org_assignments"), any(RowMapper.class), eq("church-1"), any(Date.class)))
                .thenAnswer((inv) -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("id")).thenReturn("assign-1");
                    when(rs.getString("unit_name")).thenReturn("Youth Ministry");
                    when(rs.getString("position_title")).thenReturn("Youth Leader");
                    when(rs.getString("person_name")).thenReturn("John Doe");
                    when(rs.getDate("term_end")).thenReturn(Date.valueOf(LocalDate.now().plusDays(10)));
                    return List.of(mapper.mapRow(rs, 0));
                });

        when(jdbc.query(contains("birth_date"), any(RowMapper.class), eq("church-1")))
                .thenAnswer((inv) -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("id")).thenReturn("p1");
                    when(rs.getString("first_name")).thenReturn("Grace");
                    when(rs.getString("last_name")).thenReturn("Wanjiku");
                    when(rs.getDate("birth_date")).thenReturn(Date.valueOf(LocalDate.now()));
                    return List.of(mapper.mapRow(rs, 0));
                });

        when(jdbc.queryForObject(contains("attendance_sessions"), eq(Long.class), any(), any(), any())).thenReturn(0L);
        when(jdbc.queryForObject(contains("church_events"), eq(Long.class), any(), any(), any())).thenReturn(1L);

        EngagementService service = new EngagementService(jdbc);
        AppPrincipal principal = new AppPrincipal("u1", "church-1", "admin", "Admin", List.of());

        List<EngagementService.NotificationItem> items = service.notifications(
                principal,
                Set.of("expenses.approve", "ministries.read", "members.read", "attendance.read"));

        assertTrue(items.stream().anyMatch((i) -> "APPROVAL".equals(i.kind())));
        assertTrue(items.stream().anyMatch((i) -> "TERM_EXPIRY".equals(i.kind())));
        assertTrue(items.stream().anyMatch((i) -> "BIRTHDAY".equals(i.kind())));
        assertTrue(items.stream().anyMatch((i) -> "ATTENDANCE".equals(i.kind())));
    }
}
