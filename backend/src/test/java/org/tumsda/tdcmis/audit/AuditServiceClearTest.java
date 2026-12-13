package org.tumsda.tdcmis.audit;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditServiceClearTest {
    @Test
    void clearDeletesOnlyTheRequestingChurchAndWritesSensitiveMarker() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(eq("DELETE FROM audit_logs WHERE church_id = ?"), eq("church-id"))).thenReturn(12);
        AuditService service = new AuditService(jdbcTemplate);
        AppPrincipal principal = new AppPrincipal("admin-id", "church-id", "admin", "Administrator", List.of());

        AuditService.ClearResult result = service.clear(principal, "127.0.0.1");

        assertEquals(12, result.deletedCount());
        var calls = inOrder(jdbcTemplate);
        calls.verify(jdbcTemplate).update("DELETE FROM audit_logs WHERE church_id = ?", "church-id");
        calls.verify(jdbcTemplate).update(contains("AUDIT_LOGS_CLEARED"), eq("church-id"), eq("admin-id"), eq("127.0.0.1"));
    }
}