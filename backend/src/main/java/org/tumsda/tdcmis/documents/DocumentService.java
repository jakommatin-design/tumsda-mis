package org.tumsda.tdcmis.documents;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class DocumentService {
    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png", "text/plain", "text/csv",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final JdbcTemplate jdbcTemplate;
    private final Path storageDirectory;

    public DocumentService(JdbcTemplate jdbcTemplate,
                           @Value("${tumsda.documents.directory:./data/documents}") String storageDirectory) {
        this.jdbcTemplate = jdbcTemplate;
        this.storageDirectory = Path.of(storageDirectory).toAbsolutePath().normalize();
    }

    public List<DocumentRecord> list(AppPrincipal principal, String memberId, String ministryId) {
        if (memberId != null && ministryId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A document can be attached to a member or a ministry, not both");
        }
        if (memberId != null) ensureOwner("people", memberId, principal.churchId(), "Member");
        if (ministryId != null) ensureOwner("ministries", ministryId, principal.churchId(), "Ministry");
        StringBuilder sql = new StringBuilder("""
                SELECT id, title, original_filename, content_type, file_size, category, created_at, member_id, ministry_id, archived_at
                FROM documents WHERE church_id = ? AND archived_at IS NULL
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());
        if (memberId != null) {
            sql.append(" AND member_id = ?");
            parameters.add(memberId);
        }
        if (ministryId != null) {
            sql.append(" AND ministry_id = ?");
            parameters.add(ministryId);
        }
        sql.append(" ORDER BY created_at DESC LIMIT 500");
        return jdbcTemplate.query(sql.toString(), (result, row) -> new DocumentRecord(result.getString("id"), result.getString("title"),
                result.getString("original_filename"), result.getString("content_type"), result.getLong("file_size"),
                result.getString("category"), result.getTimestamp("created_at").toInstant(),
                result.getString("member_id"), result.getString("ministry_id"), null),
                parameters.toArray());
    }

    @Transactional
    public DocumentRecord upload(AppPrincipal principal, String title, String category, MultipartFile file,
                                 String memberId, String ministryId, String remoteIp) {
        if (title == null || title.isBlank() || title.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document title is required and must be at most 200 characters");
        }
        if (category == null || category.isBlank() || category.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document category is required and must be at most 100 characters");
        }
        if (memberId != null && ministryId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A document can be attached to a member or a ministry, not both");
        }
        if (memberId != null) ensureOwner("people", memberId, principal.churchId(), "Member");
        if (ministryId != null) ensureOwner("ministries", ministryId, principal.churchId(), "Ministry");
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a file between 1 byte and 10 MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This file type is not supported");
        }
        String originalFilename = safeFilename(file.getOriginalFilename());
        String id = UUID.randomUUID().toString();
        Path target = storagePath(id);
        try {
            Files.createDirectories(storageDirectory);
            try (var input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not store the uploaded document");
        }
        try {
            jdbcTemplate.update("""
                    INSERT INTO documents (id, church_id, title, original_filename, storage_key, content_type,
                        file_size, category, uploaded_by_user_id, member_id, ministry_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), title.trim(), originalFilename, id, contentType.toLowerCase(Locale.ROOT),
                    file.getSize(), category.trim(), principal.id(), memberId, ministryId);
            jdbcTemplate.update("""
                    INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                    VALUES (?, ?, 'DOCUMENT_UPLOADED', 'DOCUMENT', ?, ?)
                    """, principal.churchId(), principal.id(), id, remoteIp);
        } catch (RuntimeException exception) {
            deleteStoredFile(target);
            throw exception;
        }
        return find(principal.churchId(), id).record();
    }

    @Transactional
    public DownloadedDocument download(AppPrincipal principal, String id, String remoteIp) {
        StoredDocument stored = find(principal.churchId(), id);
        if (stored.record().archivedAt() != null) throw new ResponseStatusException(NOT_FOUND, "Document not found");
        Path path = storagePath(stored.storageKey());
        if (!Files.isRegularFile(path)) {
            throw new ResponseStatusException(NOT_FOUND, "Document file is missing from local storage");
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip, sensitive_access)
                VALUES (?, ?, 'DOCUMENT_DOWNLOAD_REQUESTED', 'DOCUMENT', ?, ?, TRUE)
                """, principal.churchId(), principal.id(), id, remoteIp);
        return new DownloadedDocument(stored.record(), path);
    }

    @Transactional
    public void archive(AppPrincipal principal, String id, String remoteIp) {
        StoredDocument stored = find(principal.churchId(), id);
        if (stored.record().archivedAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Document is already archived");
        int updated = jdbcTemplate.update("UPDATE documents SET archived_at = CURRENT_TIMESTAMP WHERE id = ? AND church_id = ? AND archived_at IS NULL",
                id, principal.churchId());
        if (updated == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Document was changed by another request");
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'DOCUMENT_ARCHIVED', 'DOCUMENT', ?, ?)
                """, principal.churchId(), principal.id(), id, remoteIp);
    }

    private StoredDocument find(String churchId, String id) {
        List<StoredDocument> rows = jdbcTemplate.query("""
                SELECT id, title, original_filename, storage_key, content_type, file_size, category, created_at, member_id, ministry_id, archived_at
                FROM documents WHERE id = ? AND church_id = ?
                """, (result, row) -> new StoredDocument(
                new DocumentRecord(result.getString("id"), result.getString("title"),
                        result.getString("original_filename"), result.getString("content_type"),
                        result.getLong("file_size"), result.getString("category"), result.getTimestamp("created_at").toInstant(),
                        result.getString("member_id"), result.getString("ministry_id"),
                        result.getTimestamp("archived_at") == null ? null : result.getTimestamp("archived_at").toInstant()),
                result.getString("storage_key")), id, churchId);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Document not found");
        return rows.getFirst();
    }

    private void ensureOwner(String table, String ownerId, String churchId, String label) {
        if (!"people".equals(table) && !"ministries".equals(table)) throw new IllegalArgumentException("Unsupported document owner table");
        Integer exists = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ? AND church_id = ?",
                Integer.class, ownerId, churchId);
        if (exists == null || exists == 0) throw new ResponseStatusException(NOT_FOUND, label + " not found in this church");
    }

    private Path storagePath(String storageKey) {
        if (storageKey == null || !storageKey.matches("[0-9a-fA-F-]{36}")) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Stored document key is invalid");
        }
        Path path = storageDirectory.resolve(storageKey + ".blob").normalize();
        if (!path.getParent().equals(storageDirectory)) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Stored document path is invalid");
        }
        return path;
    }

    private String safeFilename(String filename) {
        if (filename == null || filename.isBlank()) return "document";
        String normalized = filename.replace('\\', '/');
        String safe = normalized.substring(normalized.lastIndexOf('/') + 1).replaceAll("[\\r\\n\\\"\\x00]", "_").trim();
        if (safe.isBlank()) return "document";
        return safe.length() > 255 ? safe.substring(safe.length() - 255) : safe;
    }

    private void deleteStoredFile(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // Orphaned files are not exposed without a matching church-scoped database record.
        }
    }

    public record DocumentRecord(String id, String title, String filename, String contentType,
                                 long fileSize, String category, Instant createdAt, String memberId, String ministryId, Instant archivedAt) { }
    public record DownloadedDocument(DocumentRecord document, Path path) { }
    private record StoredDocument(DocumentRecord record, String storageKey) { }
}