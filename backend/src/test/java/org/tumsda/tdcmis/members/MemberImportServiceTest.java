package org.tumsda.tdcmis.members;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class MemberImportServiceTest {
    @Mock
    private JdbcTemplate jdbcTemplate;

    private final AppPrincipal principal = new AppPrincipal("user-1", "church-1", "clerk", "Clerk", List.of());

    @Test
    void parsesQuotedCsvAndSuggestsColumns() {
        MemberImportService service = new MemberImportService(jdbcTemplate);
        String csv = "\uFEFFFirst Name,Last Name,Phone,Email,Address,Membership No\n"
                + "Grace,Mwangi,0712345678,grace@example.org,\"P.O. Box 12, Nairobi\",TUM-010\n";
        MockMultipartFile file = new MockMultipartFile("file", "members.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));

        MemberImportService.ParsedSheetResponse parsed = service.parseSpreadsheet(file);

        assertEquals(6, parsed.headers().size());
        assertEquals(1, parsed.rows().size());
        assertEquals("P.O. Box 12, Nairobi", parsed.rows().getFirst().get(4));
        assertEquals(0, parsed.suggestedMapping().get("firstName"));
        assertEquals(2, parsed.suggestedMapping().get("phone"));
        assertEquals(5, parsed.suggestedMapping().get("membershipNumber"));
    }

    @Test
    void parsesExcelWorkbookRows() throws Exception {
        MemberImportService service = new MemberImportService(jdbcTemplate);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Members");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Full Name");
            header.createCell(1).setCellValue("Mobile");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("Peter Omondi");
            row.createCell(1).setCellValue("0722000111");
            workbook.write(output);
        }
        MockMultipartFile file = new MockMultipartFile(
                "file", "roster.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                output.toByteArray());

        MemberImportService.ParsedSheetResponse parsed = service.parseSpreadsheet(file);

        assertEquals(List.of("Full Name", "Mobile"), parsed.headers());
        assertEquals(List.of("Peter Omondi", "0722000111"), parsed.rows().getFirst());
        assertEquals(0, parsed.suggestedMapping().get("fullName"));
        assertEquals(1, parsed.suggestedMapping().get("phone"));
    }

    @Test
    void previewDetectsNamePhoneDuplicatesAndRowErrors() throws Exception {
        MemberImportService service = new MemberImportService(jdbcTemplate);
        doAnswer(invocation -> {
            RowCallbackHandler handler = invocation.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            org.mockito.Mockito.when(rs.getString("first_name")).thenReturn("Grace");
            org.mockito.Mockito.when(rs.getString("last_name")).thenReturn("Mwangi");
            org.mockito.Mockito.when(rs.getString("phone")).thenReturn("+254 712 345 678");
            handler.processRow(rs);
            return null;
        }).when(jdbcTemplate).query(startsWith("SELECT first_name"), any(RowCallbackHandler.class), any());

        doAnswer(invocation -> null).when(jdbcTemplate).query(
                startsWith("SELECT membership_number"), any(RowCallbackHandler.class), any());

        Map<String, Integer> mapping = Map.of("firstName", 0, "lastName", 1, "phone", 2, "email", 3);
        List<List<String>> rows = List.of(
                List.of("Grace", "Mwangi", "0712345678", "grace@example.org"),
                List.of("Daniel", "Otieno", "0733111222", "bad-email"),
                List.of("Faith", "Kamau", "0711999888", "faith@example.org")
        );

        MemberImportService.ImportPreviewResponse preview = service.preview(principal, mapping, rows);

        assertEquals(3, preview.totalRows());
        assertEquals(1, preview.validCount());
        assertEquals(1, preview.duplicateCount());
        assertEquals(1, preview.errorCount());
        assertEquals(MemberImportService.RowStatus.DUPLICATE, preview.rows().get(0).status());
        assertEquals(MemberImportService.RowStatus.ERROR, preview.rows().get(1).status());
        assertEquals(MemberImportService.RowStatus.VALID, preview.rows().get(2).status());
    }

    @Test
    @SuppressWarnings("unchecked")
    void undoRejectsAlreadyUndoneBatch() {
        MemberImportService service = new MemberImportService(jdbcTemplate);
        org.mockito.Mockito.when(jdbcTemplate.query(
                        startsWith("SELECT status FROM member_import_batches"),
                        any(RowMapper.class),
                        any(Object[].class)))
                .thenReturn(List.of("UNDONE"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.undoBatch(principal, "batch-1", "127.0.0.1"));
        assertEquals(409, ex.getStatusCode().value());
    }
}
