package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancePostingServiceTest {
    @Mock
    private JdbcTemplate jdbcTemplate;

    private final AppPrincipal principal = new AppPrincipal("user-id", "church-id", "treasurer", "Treasurer", List.of());

    @Test
    @SuppressWarnings("unchecked")
    void contributionCreatesBalancedPostedJournalUsingExplicitMappings() throws Exception {
        FinancePostingService service = new FinancePostingService(jdbcTemplate);
        AtomicInteger mappingIndex = new AtomicInteger();
        doAnswer(invocation -> {
            RowMapper<String> mapper = invocation.getArgument(1);
            ResultSet result = mock(ResultSet.class);
            when(result.getString("id")).thenReturn(mappingIndex.getAndIncrement() == 0 ? "cash-account" : "income-account");
            return List.of(mapper.mapRow(result, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT a.id"), any(RowMapper.class), any(Object[].class));
        when(jdbcTemplate.queryForObject(startsWith("SELECT sequence_id"), eq(Long.class), any(Object[].class))).thenReturn(42L);

        service.postContribution(principal, "contribution-id", "General", ContributionMethod.CASH,
                "TZS", LocalDate.parse("2026-12-10"), new BigDecimal("125.40"), "receipt-4", "127.0.0.1");

        ArgumentCaptor<Object[]> headerParameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(startsWith("INSERT INTO journal_entries"), headerParameters.capture());
        assertEquals("CONTRIBUTION", headerParameters.getValue()[8]);
        assertEquals("contribution-id", headerParameters.getValue()[9]);
        ArgumentCaptor<Object[]> lines = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).update(startsWith("INSERT INTO journal_lines"), lines.capture());
        assertEquals("cash-account", lines.getAllValues().get(0)[3]);
        assertEquals(new BigDecimal("125.40"), lines.getAllValues().get(0)[6]);
        assertEquals(BigDecimal.ZERO.setScale(2), lines.getAllValues().get(0)[7]);
        assertEquals("income-account", lines.getAllValues().get(1)[3]);
        assertEquals(BigDecimal.ZERO.setScale(2), lines.getAllValues().get(1)[6]);
        assertEquals(new BigDecimal("125.40"), lines.getAllValues().get(1)[7]);
        verify(jdbcTemplate).update(startsWith("INSERT INTO audit_logs"), any(Object[].class));
    }

    @Test
    void contributionWithoutConfiguredPaymentAccountIsRejectedBeforeLedgerWrites() {
        FinancePostingService service = new FinancePostingService(jdbcTemplate);
        doAnswer(invocation -> List.of())
                .when(jdbcTemplate).query(startsWith("SELECT a.id"), any(RowMapper.class), any(Object[].class));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.postContribution(principal, "contribution-id", "General", ContributionMethod.CASH,
                        "TZS", LocalDate.parse("2026-12-10"), new BigDecimal("125.40"), null, "127.0.0.1"));

        assertEquals(400, exception.getStatusCode().value());
        assertTrue(exception.getReason().contains("payment method asset"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void contributionReversalSwapsOriginalJournalDebitsAndCredits() throws Exception {
        FinancePostingService service = new FinancePostingService(jdbcTemplate);
        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            ResultSet result = mock(ResultSet.class);
            when(result.getLong("sequence_id")).thenReturn(24L);
            when(result.getString("id")).thenReturn("original-journal");
            when(result.getString("currency")).thenReturn("TZS");
            when(result.getString("reference")).thenReturn("receipt-4");
            when(result.getString("status")).thenReturn("POSTED");
            return List.of(mapper.mapRow(result, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT sequence_id"), any(RowMapper.class), any(Object[].class));
        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            ResultSet cashLine = mock(ResultSet.class);
            when(cashLine.getString("account_id")).thenReturn("cash-account");
            when(cashLine.getBigDecimal("debit")).thenReturn(new BigDecimal("125.40"));
            when(cashLine.getBigDecimal("credit")).thenReturn(new BigDecimal("0.00"));
            when(cashLine.getString("description")).thenReturn("Contribution received");
            ResultSet fundLine = mock(ResultSet.class);
            when(fundLine.getString("account_id")).thenReturn("income-account");
            when(fundLine.getBigDecimal("debit")).thenReturn(new BigDecimal("0.00"));
            when(fundLine.getBigDecimal("credit")).thenReturn(new BigDecimal("125.40"));
            when(fundLine.getString("description")).thenReturn("Contribution received");
            return List.of(mapper.mapRow(cashLine, 0), mapper.mapRow(fundLine, 1));
        }).when(jdbcTemplate).query(startsWith("SELECT account_id"), any(RowMapper.class), any(Object[].class));
        when(jdbcTemplate.queryForObject(startsWith("SELECT sequence_id"), eq(Long.class), any(Object[].class))).thenReturn(25L);

        service.reverseContribution(principal, "original-contribution", "reversal-id",
                LocalDate.parse("2026-12-10"), "Duplicate receipt", "127.0.0.1");

        ArgumentCaptor<Object[]> header = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(startsWith("INSERT INTO journal_entries"), header.capture());
        assertEquals("CONTRIBUTION_REVERSAL", header.getValue()[8]);
        assertEquals("reversal-id", header.getValue()[9]);
        ArgumentCaptor<Object[]> lines = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).update(startsWith("INSERT INTO journal_lines"), lines.capture());
        assertEquals("cash-account", lines.getAllValues().get(0)[3]);
        assertEquals(new BigDecimal("0.00"), lines.getAllValues().get(0)[6]);
        assertEquals(new BigDecimal("125.40"), lines.getAllValues().get(0)[7]);
        assertEquals("income-account", lines.getAllValues().get(1)[3]);
        assertEquals(new BigDecimal("125.40"), lines.getAllValues().get(1)[6]);
        assertEquals(new BigDecimal("0.00"), lines.getAllValues().get(1)[7]);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sourceMappingRejectsAnAccountWithAnIncompatibleCategory() throws Exception {
        FinancePostingService service = new FinancePostingService(jdbcTemplate);
        doAnswer(invocation -> {
            RowMapper<String> mapper = invocation.getArgument(1);
            ResultSet result = mock(ResultSet.class);
            when(result.getString("category")).thenReturn("ASSET");
            return List.of(mapper.mapRow(result, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT category"), any(RowMapper.class), any(Object[].class));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.setMapping(principal,
                        new FinancePostingService.MappingRequest(FinancePostingService.MappingType.FUND_CREDIT,
                                "General", "cash-account"), "127.0.0.1"));

        assertEquals(400, exception.getStatusCode().value());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void standardTemplateCreatesMissingAccountsAndMappingsIdempotently() {
        FinancePostingService service = new FinancePostingService(jdbcTemplate);
        when(jdbcTemplate.query(startsWith("SELECT id FROM chart_accounts WHERE church_id = ? AND account_code"),
                any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbcTemplate.queryForObject(startsWith("SELECT COUNT(*) FROM finance_source_mappings"),
                eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.query(startsWith("SELECT id FROM chart_accounts WHERE church_id = ? AND account_code = ? AND active"),
                any(RowMapper.class), any(Object[].class))).thenReturn(List.of("acc-1"));
        when(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM chart_accounts WHERE church_id = ? AND active = TRUE",
                Integer.class, "church-id")).thenReturn(21);
        when(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM finance_source_mappings WHERE church_id = ?",
                Integer.class, "church-id")).thenReturn(23);

        FinancePostingService.StandardTemplateResult result = service.applyStandardTemplate(principal, "127.0.0.1");

        assertEquals(21, result.accountsCreated());
        assertEquals(23, result.mappingsCreated());
        verify(jdbcTemplate, times(21)).update(startsWith("INSERT INTO chart_accounts"), any(Object[].class));
        verify(jdbcTemplate, times(23)).update(startsWith("INSERT INTO finance_source_mappings"), any(Object[].class));
        verify(jdbcTemplate).update(startsWith("INSERT INTO audit_logs"), any(Object[].class));
    }
}