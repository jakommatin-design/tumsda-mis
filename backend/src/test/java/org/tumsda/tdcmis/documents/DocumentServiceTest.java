package org.tumsda.tdcmis.documents;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentServiceTest {
    private static final String DOCUMENT_ID = "9c1baf15-7cc1-4bb3-926b-f47c0d0e76f3";

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    @SuppressWarnings("unchecked")
    void documentDownloadIsRecordedAsSensitiveChurchScopedAuditEvent(@TempDir Path storageDirectory) throws Exception {
        ResultSet result = mock(ResultSet.class);
        when(result.getString("id")).thenReturn(DOCUMENT_ID);
        when(result.getString("title")).thenReturn("Minutes");
        when(result.getString("original_filename")).thenReturn("minutes.pdf");
        when(result.getString("storage_key")).thenReturn(DOCUMENT_ID);
        when(result.getString("content_type")).thenReturn("application/pdf");
        when(result.getLong("file_size")).thenReturn(4L);
        when(result.getString("category")).thenReturn("Governance");
        when(result.getString("member_id")).thenReturn(null);
        when(result.getString("ministry_id")).thenReturn(null);
        when(result.getTimestamp("created_at")).thenReturn(Timestamp.from(Instant.parse("2026-12-10T12:00:00Z")));
        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(result, 0));
        }).when(jdbcTemplate).query(startsWith("SELECT id, title, original_filename"), any(RowMapper.class), any(Object[].class));

        Files.createDirectories(storageDirectory);
        Path storedFile = storageDirectory.resolve(DOCUMENT_ID + ".blob");
        Files.writeString(storedFile, "data");

        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "admin", "Admin", List.of());
        String remoteIp = "127.0.0.1";
        DocumentService service = new DocumentService(jdbcTemplate, storageDirectory.toString());

        DocumentService.DownloadedDocument download = service.download(principal, DOCUMENT_ID, remoteIp);

        assertEquals(storedFile, download.path());
        ArgumentCaptor<String> auditSql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> auditParameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(auditSql.capture(), auditParameters.capture());
        assertTrue(auditSql.getValue().contains("DOCUMENT_DOWNLOAD_REQUESTED"));
        assertTrue(auditSql.getValue().contains("sensitive_access"));
        assertTrue(auditSql.getValue().contains("TRUE"));
        assertArrayEquals(new Object[]{"church-id", "user-id", DOCUMENT_ID, remoteIp}, auditParameters.getValue());
    }
}