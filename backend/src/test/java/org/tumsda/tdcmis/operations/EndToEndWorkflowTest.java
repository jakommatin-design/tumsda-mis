package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;
import org.tumsda.tdcmis.api.SetupService;
import org.tumsda.tdcmis.api.SystemController;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;
import org.tumsda.tdcmis.giving.ContributionService;
import org.tumsda.tdcmis.members.CloudinaryPhotoService;
import org.tumsda.tdcmis.members.MemberImportService;
import org.tumsda.tdcmis.members.MemberService;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EndToEndWorkflowTest {
    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private FinancePostingService financePostingService;
    @Mock
    private PeriodControlService periodControlService;
    @Mock
    private CloudinaryPhotoService photoService;

    private final AppPrincipal principal = new AppPrincipal("user-1", "church-1", "treasurer", "Treasurer", List.of());

    @Test
    @SuppressWarnings("unchecked")
    void setupImportRecordReverseAndReceiptPdfWorkflow() throws Exception {
        // 1. Setup status verification
        SetupService setupService = new SetupService(jdbcTemplate);
        doAnswer((inv) -> {
            RowMapper<?> mapper = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("code")).thenReturn("TUMSDA");
            when(rs.getString("name")).thenReturn("TUMSDA Church");
            when(rs.getString("phone")).thenReturn("0712000000");
            when(rs.getString("email")).thenReturn("treasury@tumsda.org");
            when(rs.getString("address")).thenReturn("Mombasa");
            when(rs.getString("default_currency")).thenReturn("KES");
            when(rs.getBoolean("currency_confirmed")).thenReturn(true);
            when(rs.getBoolean("profile_completed")).thenReturn(true);
            return List.of(mapper.mapRow(rs, 0));
        }).when(jdbcTemplate).query(contains("FROM churches WHERE id = ?"), any(RowMapper.class), eq("church-1"));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("church-1"))).thenReturn(2);

        SetupService.SetupStatus status = setupService.status(principal);
        assertTrue(status.checklistComplete());
        assertEquals("KES", status.defaultCurrency());

        // 2. Import parse check
        MemberImportService importService = new MemberImportService(jdbcTemplate);
        String csv = "First Name,Last Name,Phone\nGrace,Mwangi,0712345678\n";
        MemberImportService.ParsedSheetResponse parsed = importService.parseSpreadsheet(
                new MockMultipartFile("file", "members.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, parsed.rows().size());

        // 3. Record contribution (cent-exact BigDecimal + idempotency key)
        ContributionService contributionService = new ContributionService(jdbcTemplate, financePostingService, periodControlService);
        when(jdbcTemplate.query(contains("c.idempotency_key = ?"), any(RowMapper.class), eq("church-1"), eq("idem-e2e-1")))
                .thenReturn(List.of());
        when(jdbcTemplate.query(contains("c.method = ?"), any(RowMapper.class), any(), any(), any()))
                .thenReturn(List.of());

        ContributionService.ContributionRecord recorded = contributionService.create(
                principal,
                new ContributionService.CreateContributionRequest(
                        "Grace Mwangi", "Tithe", LocalDate.of(2026, 12, 11),
                        new BigDecimal("2500.00"), "KES", ContributionMethod.MOBILE_MONEY,
                        "UK12ABCD34", "Sabbath tithe", null, "idem-e2e-1", null),
                "127.0.0.1");
        assertEquals("2500.00", recorded.amount());
        assertEquals("RECEIPT", recorded.entryType());

        // 4. Reverse contribution with mandatory reason
        doAnswer((inv) -> {
            RowMapper<?> mapper = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getLong("sequence_id")).thenReturn(10L);
            when(rs.getString("id")).thenReturn(recorded.id());
            when(rs.getString("donor_name")).thenReturn("Grace Mwangi");
            when(rs.getString("fund")).thenReturn("Tithe");
            when(rs.getDate("received_on")).thenReturn(Date.valueOf(LocalDate.of(2026, 12, 11)));
            when(rs.getBigDecimal("amount")).thenReturn(new BigDecimal("2500.00"));
            when(rs.getString("currency")).thenReturn("KES");
            when(rs.getString("method")).thenReturn("MOBILE_MONEY");
            when(rs.getString("reference")).thenReturn("UK12ABCD34");
            when(rs.getString("entry_type")).thenReturn("RECEIPT");
            return List.of(mapper.mapRow(rs, 0));
        }).when(jdbcTemplate).query(contains("FOR UPDATE"), any(RowMapper.class), eq(recorded.id()), eq("church-1"));
        when(jdbcTemplate.queryForObject(contains("reversal_of_sequence_id = ?"), eq(Integer.class), eq("church-1"), eq(10L)))
                .thenReturn(0);

        ContributionService.ContributionRecord reversal = contributionService.reverse(
                principal,
                recorded.id(),
                "Duplicate mobile money entry",
                LocalDate.of(2026, 12, 11),
                "127.0.0.1");
        assertEquals("-2500.00", reversal.amount());
        assertEquals("REVERSAL", reversal.entryType());

        // 5. Generate receipt PDF
        when(jdbcTemplate.query(contains("WHERE c.church_id = ? AND c.id = ?"), any(RowMapper.class), eq("church-1"), eq(recorded.id())))
                .thenReturn(List.of(recorded));
        doAnswer((inv) -> {
            RowMapper<?> mapper = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("name")).thenReturn("TUMSDA Church");
            when(rs.getString("phone")).thenReturn("0712000000");
            when(rs.getString("email")).thenReturn("treasury@tumsda.org");
            when(rs.getString("address")).thenReturn("Mombasa");
            when(rs.getString("default_currency")).thenReturn("KES");
            return List.of(mapper.mapRow(rs, 0));
        }).when(jdbcTemplate).query(contains("SELECT name, phone, email"), any(RowMapper.class), eq("church-1"));

        MoneyDocumentService documentService = new MoneyDocumentService(jdbcTemplate, contributionService);
        byte[] pdf = documentService.receiptPdf(principal, recorded.id());
        assertTrue(pdf.length > 100);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }

    @Test
    @SuppressWarnings("unchecked")
    void memberPageAndBackupStatusWorkCleanly() throws Exception {
        MemberService memberService = new MemberService(jdbcTemplate, photoService);
        when(jdbcTemplate.queryForObject(contains("SELECT COUNT(*) FROM people p"), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);
        when(jdbcTemplate.query(contains("ORDER BY p.last_name, p.first_name LIMIT ? OFFSET ?"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());

        MemberService.MemberPage page = memberService.searchPage(principal, null, 0, 50);
        assertEquals(0L, page.totalCount());
        assertFalse(page.hasMore());

        ObjectProvider<DataSource> dsProvider = mock(ObjectProvider.class);
        DataSource ds = mock(DataSource.class);
        when(dsProvider.getIfAvailable()).thenReturn(ds);
        when(ds.getConnection()).thenReturn(mock(Connection.class));
        ObjectProvider<JdbcTemplate> jdbcProvider = mock(ObjectProvider.class);
        when(jdbcProvider.getIfAvailable()).thenReturn(jdbcTemplate);

        when(jdbcTemplate.query(contains("flyway_schema_history"), any(RowMapper.class)))
                .thenReturn(List.of("15"));
        when(jdbcTemplate.queryForObject(contains("FROM people WHERE church_id = ?"), eq(Long.class), eq("church-1")))
                .thenReturn(42L);
        when(jdbcTemplate.queryForObject(contains("FROM contributions WHERE church_id = ?"), eq(Long.class), eq("church-1")))
                .thenReturn(15L);
        when(jdbcTemplate.query(contains("FROM audit_logs WHERE church_id = ?"), any(RowMapper.class), eq("church-1")))
                .thenReturn(List.of(Instant.now()));

        SystemController controller = new SystemController(dsProvider, jdbcProvider);
        SystemController.BackupStatus backup = controller.backupStatus(principal);
        assertEquals("CONNECTED", backup.databaseStatus());
        assertEquals("V15", backup.schemaVersion());
        assertEquals(42L, backup.activeMembers());
    }
}
