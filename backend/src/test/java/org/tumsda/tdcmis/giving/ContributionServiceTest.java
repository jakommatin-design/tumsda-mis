package org.tumsda.tdcmis.giving;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.operations.FinancePostingService;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContributionServiceTest {
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final FinancePostingService financePostingService = mock(FinancePostingService.class);
    private final ContributionService contributionService = new ContributionService(jdbcTemplate, financePostingService);
    private final AppPrincipal principal = new AppPrincipal("user-id", "church-id", "clerk", "Clerk", List.of());

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        ResultSet original = mock(ResultSet.class);
        when(original.getLong("sequence_id")).thenReturn(41L);
        when(original.getString("id")).thenReturn("receipt-id");
        when(original.getString("donor_name")).thenReturn("Donor");
        when(original.getString("fund")).thenReturn("General");
        when(original.getDate("received_on")).thenReturn(Date.valueOf(LocalDate.parse("2026-12-01")));
        when(original.getBigDecimal("amount")).thenReturn(new BigDecimal("125.40"));
        when(original.getString("currency")).thenReturn("TZS");
        when(original.getString("method")).thenReturn("CASH");
        when(original.getString("reference")).thenReturn("receipt-1");
        when(original.getString("entry_type")).thenReturn("RECEIPT");
        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(original, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT sequence_id"), any(RowMapper.class), any(Object[].class));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("church-id"), eq(41L))).thenReturn(0);
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);
    }

    @Test
    void reversalAddsAnEqualNegativeEntryAndKeepsTheOriginalReference() {
        ContributionService.ContributionRecord reversal = contributionService.reverse(
                principal, "receipt-id", "Duplicate receipt", LocalDate.parse("2026-12-10"), "127.0.0.1");

        assertEquals("REVERSAL", reversal.entryType());
        assertEquals("-125.40", reversal.amount());
        assertEquals("receipt-id", reversal.reversalOfId());
        assertEquals("Duplicate receipt", reversal.reversalReason());
        verify(jdbcTemplate).update(startsWith("INSERT INTO contributions"), any(Object[].class));
        verify(jdbcTemplate).update(startsWith("INSERT INTO audit_logs"), any(Object[].class));
    }

    @Test
    void alreadyReversedReceiptCannotBeReversedAgain() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("church-id"), eq(41L))).thenReturn(1);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> contributionService.reverse(principal, "receipt-id", "Correction", LocalDate.now(), "127.0.0.1"));

        assertEquals(409, exception.getStatusCode().value());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void reversalLookupIsRestrictedToTheSignedInChurch() throws Exception {
        doAnswer(invocation -> List.of())
                .when(jdbcTemplate).query(startsWith("SELECT sequence_id"), any(RowMapper.class), any(Object[].class));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> contributionService.reverse(principal, "other-church-receipt", "Correction", LocalDate.now(), "127.0.0.1"));

        assertEquals(404, exception.getStatusCode().value());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }
}