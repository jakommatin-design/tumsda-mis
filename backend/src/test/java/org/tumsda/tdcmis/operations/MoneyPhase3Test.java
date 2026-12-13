package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;
import org.tumsda.tdcmis.giving.ContributionService;
import org.tumsda.tdcmis.members.CloudinaryPhotoService;
import org.tumsda.tdcmis.members.MemberService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MoneyPhase3Test {
    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private FinancePostingService financePostingService;
    @Mock
    private CloudinaryPhotoService photoService;

    private final AppPrincipal principal = new AppPrincipal("user-1", "church-1", "treasurer", "Treasurer", List.of());

    @Test
    @SuppressWarnings("unchecked")
    void closedPeriodRejectsTransactions() throws Exception {
        PeriodControlService periodService = new PeriodControlService(jdbcTemplate);
        doAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("label")).thenReturn("Nov 2026");
            when(rs.getDate("period_start")).thenReturn(Date.valueOf("2026-11-01"));
            when(rs.getDate("period_end")).thenReturn(Date.valueOf("2026-11-30"));
            return List.of(mapper.mapRow(rs, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT label, period_start"), any(RowMapper.class), any(Object[].class));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> periodService.assertOpenPeriod("church-1", LocalDate.parse("2026-11-15")));
        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    @SuppressWarnings("unchecked")
    void contributionIdempotencyKeyReturnsExistingReceiptWithoutInserting() throws Exception {
        PeriodControlService periodService = mock(PeriodControlService.class);
        ContributionService service = new ContributionService(jdbcTemplate, financePostingService, periodService);
        ContributionService.ContributionRecord existing = new ContributionService.ContributionRecord(
                "contrib-1", "Grace Mwangi", "Tithe", LocalDate.parse("2026-12-11"),
                "2500.00", "KES", "CASH", null, null, "RECEIPT", null, null, false,
                Instant.parse("2026-12-11T09:00:00Z"), null, "idem-123");

        when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq("church-1"), eq("idem-123")))
                .thenReturn(List.of(existing));

        ContributionService.ContributionRecord result = service.create(
                principal,
                new ContributionService.CreateContributionRequest(
                        "Grace Mwangi", "Tithe", LocalDate.parse("2026-12-11"),
                        new BigDecimal("2500.00"), "KES", ContributionMethod.CASH,
                        null, null, null, "idem-123"),
                "127.0.0.1");

        assertEquals("contrib-1", result.id());
        verify(jdbcTemplate, never()).update(startsWith("INSERT INTO contributions"), any(Object[].class));
    }

    @Test
    void mpesaContributionRequiresValidReferenceFormat() {
        PeriodControlService periodService = mock(PeriodControlService.class);
        ContributionService service = new ContributionService(jdbcTemplate, financePostingService, periodService);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(
                        principal,
                        new ContributionService.CreateContributionRequest(
                                "Grace Mwangi", "Tithe", LocalDate.parse("2026-12-11"),
                                new BigDecimal("500.00"), "KES", ContributionMethod.MOBILE_MONEY,
                                "BAD REF!", null, null, null),
                        "127.0.0.1"));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void optimisticLockDetectsConcurrentMemberUpdate() {
        MemberService memberService = new MemberService(jdbcTemplate, photoService);
        when(jdbcTemplate.queryForObject(
                startsWith("SELECT COUNT(*) FROM people"), eq(Integer.class), eq("member-1"), eq("church-1")))
                .thenReturn(1);
        when(jdbcTemplate.update(startsWith("UPDATE people SET first_name"), any(Object[].class))).thenReturn(0);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> memberService.update(
                        principal,
                        "member-1",
                        new MemberService.MemberWriteRequest(
                                "Grace", null, "Mwangi", null, null, null, null, null, null,
                                MemberService.BaptismStatus.UNCONFIRMED, null, 2L),
                        "127.0.0.1"));
        assertEquals(409, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("changed by another user"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void generatesValidPdfReceiptAndExcelReport() {
        ContributionService contributionService = mock(ContributionService.class);
        when(contributionService.getById(principal, "contrib-1")).thenReturn(
                new ContributionService.ContributionRecord(
                        "contrib-1", "Grace Mwangi", "Tithe", LocalDate.parse("2026-12-11"),
                        "5000.00", "KES", "MOBILE_MONEY", "UB12XYZ890", null, "RECEIPT",
                        null, null, false, Instant.now()));
        when(jdbcTemplate.query(startsWith("SELECT name, phone"), any(RowMapper.class), eq("church-1")))
                .thenReturn(List.of());

        MoneyDocumentService docService = new MoneyDocumentService(jdbcTemplate, contributionService);
        byte[] receiptPdf = docService.receiptPdf(principal, "contrib-1");
        assertTrue(new String(receiptPdf, 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"));

        when(jdbcTemplate.query(startsWith("SELECT fund, currency"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());
        when(jdbcTemplate.query(startsWith("SELECT method, currency"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());

        byte[] xlsx = docService.reportExcel(
                principal, MoneyDocumentService.ReportTemplate.GIVING_SUMMARY,
                LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"));
        assertTrue(xlsx.length > 500);
        assertEquals('P', (char) xlsx[0]);
        assertEquals('K', (char) xlsx[1]);
    }
}
