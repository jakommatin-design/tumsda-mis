package org.tumsda.tdcmis.members;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MemberImportService {
    private static final int MAX_ROWS = 2000;
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("M/d/yyyy")
    );

    private final JdbcTemplate jdbcTemplate;

    public MemberImportService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public ParsedSheetResponse parseSpreadsheet(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a CSV or Excel file to import.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ResponseStatusException(BAD_REQUEST, "Import file must be 5 MB or smaller.");
        }
        String filename = file.getOriginalFilename() == null ? "members.csv" : file.getOriginalFilename().trim();
        String lower = filename.toLowerCase(Locale.ROOT);
        List<List<String>> table;
        try {
            byte[] bytes = file.getBytes();
            if (lower.endsWith(".csv") || lower.endsWith(".txt")) {
                table = parseCsv(new String(bytes, StandardCharsets.UTF_8));
            } else if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
                table = parseExcel(bytes);
            } else {
                throw new ResponseStatusException(BAD_REQUEST, "Unsupported file type. Upload a .csv, .xlsx, or .xls file.");
            }
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ResponseStatusException(BAD_REQUEST, "Could not read this spreadsheet. Verify it is a valid CSV or Excel file.");
        }

        if (table.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "The spreadsheet has no rows.");
        }
        List<String> rawHeaders = table.getFirst();
        if (rawHeaders.stream().allMatch(String::isBlank)) {
            throw new ResponseStatusException(BAD_REQUEST, "The first row must contain column headers.");
        }
        int width = rawHeaders.size();
        List<String> headers = new ArrayList<>(width);
        for (int i = 0; i < width; i++) {
            String cell = rawHeaders.get(i).trim();
            headers.add(cell.isEmpty() ? "Column " + (i + 1) : cell);
        }

        List<List<String>> dataRows = new ArrayList<>();
        for (int r = 1; r < table.size(); r++) {
            List<String> source = table.get(r);
            List<String> normalized = new ArrayList<>(width);
            boolean nonEmpty = false;
            for (int c = 0; c < width; c++) {
                String value = c < source.size() ? source.get(c).trim() : "";
                if (!value.isEmpty()) nonEmpty = true;
                normalized.add(value);
            }
            if (nonEmpty) {
                if (dataRows.size() >= MAX_ROWS) {
                    throw new ResponseStatusException(BAD_REQUEST, "Import is limited to " + MAX_ROWS + " member rows per batch.");
                }
                dataRows.add(normalized);
            }
        }
        if (dataRows.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "No member rows were found below the header row.");
        }

        return new ParsedSheetResponse(filename, headers, dataRows, suggestMapping(headers));
    }

    public ImportPreviewResponse preview(AppPrincipal principal, Map<String, Integer> columnMapping, List<List<String>> rows) {
        EvaluationResult evaluated = evaluateRows(principal.churchId(), columnMapping, rows);
        int valid = 0;
        int duplicates = 0;
        int errors = 0;
        for (EvaluatedRow row : evaluated.rows()) {
            switch (row.preview().status()) {
                case VALID -> valid++;
                case DUPLICATE -> duplicates++;
                case ERROR -> errors++;
            }
        }
        List<ImportPreviewRow> previewRows = evaluated.rows().stream().map(EvaluatedRow::preview).toList();
        return new ImportPreviewResponse(previewRows.size(), valid, duplicates, errors, previewRows);
    }

    @Transactional
    public ImportCommitResponse commit(
            AppPrincipal principal,
            String filename,
            boolean skipDuplicates,
            Map<String, Integer> columnMapping,
            List<List<String>> rows,
            String remoteIp) {
        EvaluationResult evaluated = evaluateRows(principal.churchId(), columnMapping, rows);
        List<EvaluatedRow> toInsert = new ArrayList<>();
        List<ImportRowIssue> rowErrors = new ArrayList<>();
        int skippedDuplicates = 0;
        int errorCount = 0;

        for (EvaluatedRow row : evaluated.rows()) {
            ImportPreviewRow preview = row.preview();
            if (preview.status() == RowStatus.ERROR) {
                errorCount++;
                rowErrors.add(new ImportRowIssue(preview.rowNumber(), preview.status(), preview.message()));
            } else if (preview.status() == RowStatus.DUPLICATE && skipDuplicates) {
                skippedDuplicates++;
                rowErrors.add(new ImportRowIssue(preview.rowNumber(), preview.status(), preview.message()));
            } else {
                toInsert.add(row);
            }
        }

        if (toInsert.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "No valid member rows are ready to import. Fix row errors or allow duplicates first.");
        }

        String batchId = UUID.randomUUID().toString();
        String safeFilename = (filename == null || filename.isBlank()) ? "members-import.csv" : limit(filename.trim(), 255);
        jdbcTemplate.update("""
                INSERT INTO member_import_batches
                    (id, church_id, imported_by_user_id, filename, imported_count, skipped_count, status)
                VALUES (?, ?, ?, ?, ?, ?, 'COMPLETED')
                """, batchId, principal.churchId(), principal.id(), safeFilename, toInsert.size(), skippedDuplicates);

        for (EvaluatedRow row : toInsert) {
            ImportPreviewRow p = row.preview();
            String personId = UUID.randomUUID().toString();
            String membershipId = UUID.randomUUID().toString();
            jdbcTemplate.update("""
                    INSERT INTO people
                        (id, church_id, first_name, middle_name, last_name, preferred_name, phone, email, address,
                         baptism_status, baptism_date, import_batch_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, personId, principal.churchId(), p.firstName(), nullable(p.middleName()), p.lastName(),
                    nullable(p.preferredName()), nullable(p.phone()), nullable(p.email()), nullable(p.address()),
                    p.baptismStatus().name(), p.baptismDate() == null ? null : Date.valueOf(p.baptismDate()), batchId);
            jdbcTemplate.update("""
                    INSERT INTO memberships (id, church_id, person_id, membership_number, status, membership_date)
                    VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                    """, membershipId, principal.churchId(), personId, nullable(p.membershipNumber()),
                    p.membershipDate() == null ? null : Date.valueOf(p.membershipDate()));
        }

        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'MEMBER_IMPORT_BATCH', 'MEMBER_IMPORT_BATCH', ?, ?)
                """, principal.churchId(), principal.id(), batchId, remoteIp);

        return new ImportCommitResponse(batchId, safeFilename, toInsert.size(), skippedDuplicates, errorCount, rowErrors);
    }

    public List<ImportBatchSummary> recentBatches(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT id, filename, imported_count, skipped_count, status, created_at, undone_at
                FROM member_import_batches
                WHERE church_id = ?
                ORDER BY created_at DESC
                LIMIT 20
                """, (rs, row) -> new ImportBatchSummary(
                rs.getString("id"),
                rs.getString("filename"),
                rs.getInt("imported_count"),
                rs.getInt("skipped_count"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("undone_at") == null ? null : rs.getTimestamp("undone_at").toInstant()
        ), principal.churchId());
    }

    @Transactional
    public UndoBatchResponse undoBatch(AppPrincipal principal, String batchId, String remoteIp) {
        List<String> statuses = jdbcTemplate.query("""
                SELECT status FROM member_import_batches WHERE id = ? AND church_id = ? FOR UPDATE
                """, (rs, row) -> rs.getString("status"), batchId, principal.churchId());
        if (statuses.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Import batch not found.");
        }
        if ("UNDONE".equals(statuses.getFirst())) {
            throw new ResponseStatusException(CONFLICT, "This import batch has already been undone.");
        }

        List<String> personIds = jdbcTemplate.query("""
                SELECT id FROM people WHERE church_id = ? AND import_batch_id = ?
                """, (rs, row) -> rs.getString("id"), principal.churchId(), batchId);

        int removedCount = 0;
        if (!personIds.isEmpty()) {
            try {
                jdbcTemplate.update("""
                        DELETE m FROM memberships m
                        JOIN people p ON p.church_id = m.church_id AND p.id = m.person_id
                        WHERE p.church_id = ? AND p.import_batch_id = ?
                        """, principal.churchId(), batchId);
                removedCount = jdbcTemplate.update("""
                        DELETE FROM people WHERE church_id = ? AND import_batch_id = ?
                        """, principal.churchId(), batchId);
            } catch (DataIntegrityViolationException exception) {
                throw new ResponseStatusException(CONFLICT,
                        "Cannot undo this import batch because one or more imported members are already referenced by attendance, ministry, or documents.");
            }
        }

        jdbcTemplate.update("""
                UPDATE member_import_batches
                SET status = 'UNDONE', undone_at = CURRENT_TIMESTAMP, undone_by_user_id = ?
                WHERE id = ? AND church_id = ?
                """, principal.id(), batchId, principal.churchId());

        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'MEMBER_IMPORT_UNDONE', 'MEMBER_IMPORT_BATCH', ?, ?)
                """, principal.churchId(), principal.id(), batchId, remoteIp);

        return new UndoBatchResponse(batchId, removedCount, "UNDONE");
    }

    private EvaluationResult evaluateRows(
            String churchId,
            Map<String, Integer> columnMapping,
            List<List<String>> rows) {
        if (rows == null || rows.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "No rows supplied for import.");
        }
        if (rows.size() > MAX_ROWS) {
            throw new ResponseStatusException(BAD_REQUEST, "Import is limited to " + MAX_ROWS + " member rows per batch.");
        }

        Set<String> existingNamePhoneKeys = new HashSet<>();
        jdbcTemplate.query("""
                SELECT first_name, last_name, phone FROM people WHERE church_id = ? AND active = TRUE
                """, rs -> {
            String key = namePhoneKey(rs.getString("first_name"), rs.getString("last_name"), rs.getString("phone"));
            if (key != null) {
                existingNamePhoneKeys.add(key);
            }
        }, churchId);

        Set<String> existingMembershipNumbers = new HashSet<>();
        jdbcTemplate.query("""
                SELECT membership_number FROM memberships WHERE church_id = ? AND membership_number IS NOT NULL
                """, rs -> {
            String num = rs.getString("membership_number");
            if (num != null && !num.isBlank()) {
                existingMembershipNumbers.add(num.trim().toUpperCase(Locale.ROOT));
            }
        }, churchId);

        Set<String> seenFileNamePhoneKeys = new HashSet<>();
        Set<String> seenFileMembershipNumbers = new HashSet<>();
        List<EvaluatedRow> evaluatedRows = new ArrayList<>(rows.size());

        for (int index = 0; index < rows.size(); index++) {
            int sheetRowNumber = index + 2;
            List<String> row = rows.get(index);
            String fullName = cell(row, columnMapping, "fullName");
            String firstName = cell(row, columnMapping, "firstName");
            String middleName = cell(row, columnMapping, "middleName");
            String lastName = cell(row, columnMapping, "lastName");

            if ((firstName.isEmpty() || lastName.isEmpty()) && !fullName.isEmpty()) {
                String[] parts = fullName.trim().split("\\s+");
                if (firstName.isEmpty() && parts.length >= 1) firstName = parts[0];
                if (lastName.isEmpty() && parts.length >= 2) {
                    lastName = parts[parts.length - 1];
                    if (middleName.isEmpty() && parts.length > 2) {
                        middleName = String.join(" ", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1));
                    }
                }
            }

            String preferredName = cell(row, columnMapping, "preferredName");
            String phone = cell(row, columnMapping, "phone");
            String email = cell(row, columnMapping, "email");
            String address = cell(row, columnMapping, "address");
            String membershipNumber = cell(row, columnMapping, "membershipNumber");
            String rawMembershipDate = cell(row, columnMapping, "membershipDate");
            String rawBaptismStatus = cell(row, columnMapping, "baptismStatus");
            String rawBaptismDate = cell(row, columnMapping, "baptismDate");

            List<String> errors = new ArrayList<>();
            if (firstName.isEmpty()) errors.add("First name is required");
            if (lastName.isEmpty()) errors.add("Last name is required");
            if (firstName.length() > 100) errors.add("First name exceeds 100 chars");
            if (middleName.length() > 100) errors.add("Middle name exceeds 100 chars");
            if (lastName.length() > 100) errors.add("Last name exceeds 100 chars");
            if (preferredName.length() > 100) errors.add("Preferred name exceeds 100 chars");
            if (phone.length() > 50) errors.add("Phone exceeds 50 chars");
            if (email.length() > 255) errors.add("Email exceeds 255 chars");
            if (!email.isEmpty() && !EMAIL_PATTERN.matcher(email).matches()) {
                errors.add("Invalid email format");
            }
            if (address.length() > 1000) errors.add("Address exceeds 1000 chars");
            if (membershipNumber.length() > 80) errors.add("Membership number exceeds 80 chars");

            LocalDate membershipDate = null;
            if (!rawMembershipDate.isEmpty()) {
                membershipDate = parseDate(rawMembershipDate);
                if (membershipDate == null) errors.add("Unrecognized membership date '" + rawMembershipDate + "'");
            }

            LocalDate baptismDate = null;
            if (!rawBaptismDate.isEmpty()) {
                baptismDate = parseDate(rawBaptismDate);
                if (baptismDate == null) {
                    errors.add("Unrecognized baptism date '" + rawBaptismDate + "'");
                } else if (baptismDate.isAfter(LocalDate.now())) {
                    errors.add("Baptism date cannot be in the future");
                }
            }

            MemberService.BaptismStatus baptismStatus = parseBaptismStatus(rawBaptismStatus, baptismDate, errors);
            if (baptismStatus != MemberService.BaptismStatus.BAPTIZED && baptismDate != null) {
                errors.add("Baptism date requires Baptized status");
            }

            if (!membershipNumber.isEmpty()) {
                String upperNum = membershipNumber.trim().toUpperCase(Locale.ROOT);
                if (existingMembershipNumbers.contains(upperNum)) {
                    errors.add("Membership number already exists in directory");
                } else if (!seenFileMembershipNumbers.add(upperNum)) {
                    errors.add("Duplicate membership number within file");
                }
            }

            RowStatus status;
            String message;
            if (!errors.isEmpty()) {
                status = RowStatus.ERROR;
                message = String.join("; ", errors);
            } else {
                String npKey = namePhoneKey(firstName, lastName, phone);
                if (npKey != null && existingNamePhoneKeys.contains(npKey)) {
                    status = RowStatus.DUPLICATE;
                    message = "Matches an existing member (same name and phone)";
                } else if (npKey != null && !seenFileNamePhoneKeys.add(npKey)) {
                    status = RowStatus.DUPLICATE;
                    message = "Duplicate row in spreadsheet (same name and phone)";
                } else {
                    status = RowStatus.VALID;
                    message = "Ready to import";
                }
            }

            ImportPreviewRow preview = new ImportPreviewRow(
                    sheetRowNumber,
                    status,
                    message,
                    firstName,
                    nullable(middleName),
                    lastName,
                    nullable(preferredName),
                    nullable(phone),
                    nullable(email),
                    nullable(address),
                    nullable(membershipNumber),
                    membershipDate,
                    baptismStatus,
                    baptismDate
            );
            evaluatedRows.add(new EvaluatedRow(preview));
        }
        return new EvaluationResult(evaluatedRows);
    }

    private MemberService.BaptismStatus parseBaptismStatus(String raw, LocalDate baptismDate, List<String> errors) {
        if (raw == null || raw.isBlank()) {
            return baptismDate != null ? MemberService.BaptismStatus.BAPTIZED : MemberService.BaptismStatus.UNCONFIRMED;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (normalized) {
            case "BAPTIZED", "YES", "TRUE", "Y", "1" -> MemberService.BaptismStatus.BAPTIZED;
            case "NOT_BAPTIZED", "NO", "FALSE", "N", "0", "UNBAPTIZED" -> MemberService.BaptismStatus.NOT_BAPTIZED;
            case "UNCONFIRMED", "UNKNOWN" -> MemberService.BaptismStatus.UNCONFIRMED;
            default -> {
                errors.add("Unknown baptism status '" + raw + "'");
                yield MemberService.BaptismStatus.UNCONFIRMED;
            }
        };
    }

    private LocalDate parseDate(String raw) {
        String clean = raw.trim();
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(clean, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }

    private String cell(List<String> row, Map<String, Integer> mapping, String field) {
        if (mapping == null) return "";
        Integer index = mapping.get(field);
        if (index == null || index < 0 || index >= row.size()) return "";
        String value = row.get(index);
        return value == null ? "" : value.trim();
    }

    static String namePhoneKey(String firstName, String lastName, String phone) {
        if (firstName == null || lastName == null || phone == null) return null;
        String normPhone = normalizePhone(phone);
        if (normPhone.isEmpty()) return null;
        String normName = (firstName.trim() + " " + lastName.trim())
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        if (normName.isBlank()) return null;
        return normName + "|" + normPhone;
    }

    static String normalizePhone(String phone) {
        String digits = phone.replaceAll("\\D+", "");
        if (digits.length() >= 9) {
            return digits.substring(digits.length() - 9);
        }
        return digits;
    }

    private Map<String, Integer> suggestMapping(List<String> headers) {
        Map<String, Integer> mapping = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String key = headers.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
            if (!mapping.containsKey("firstName") && (key.equals("first name") || key.equals("firstname") || key.equals("given name"))) {
                mapping.put("firstName", i);
            } else if (!mapping.containsKey("middleName") && (key.equals("middle name") || key.equals("middlename") || key.equals("other name"))) {
                mapping.put("middleName", i);
            } else if (!mapping.containsKey("lastName") && (key.equals("last name") || key.equals("lastname") || key.equals("surname") || key.equals("family name"))) {
                mapping.put("lastName", i);
            } else if (!mapping.containsKey("fullName") && (key.equals("full name") || key.equals("fullname") || key.equals("name") || key.equals("member name"))) {
                mapping.put("fullName", i);
            } else if (!mapping.containsKey("preferredName") && (key.equals("preferred name") || key.equals("nickname"))) {
                mapping.put("preferredName", i);
            } else if (!mapping.containsKey("phone") && (key.contains("phone") || key.contains("mobile") || key.contains("tel"))) {
                mapping.put("phone", i);
            } else if (!mapping.containsKey("email") && key.contains("email")) {
                mapping.put("email", i);
            } else if (!mapping.containsKey("address") && (key.contains("address") || key.contains("residence") || key.contains("location"))) {
                mapping.put("address", i);
            } else if (!mapping.containsKey("membershipNumber") && (key.contains("membership no") || key.contains("membership number") || key.contains("member no") || key.equals("member id"))) {
                mapping.put("membershipNumber", i);
            } else if (!mapping.containsKey("membershipDate") && (key.contains("membership date") || key.contains("joined"))) {
                mapping.put("membershipDate", i);
            } else if (!mapping.containsKey("baptismStatus") && key.contains("baptism") && !key.contains("date")) {
                mapping.put("baptismStatus", i);
            } else if (!mapping.containsKey("baptismDate") && key.contains("baptism") && key.contains("date")) {
                mapping.put("baptismDate", i);
            }
        }
        return mapping;
    }

    private List<List<String>> parseExcel(byte[] bytes) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() == 0) {
                return List.of();
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();
            List<List<String>> rows = new ArrayList<>();
            int maxCol = 0;
            for (Row row : sheet) {
                if (row.getLastCellNum() > maxCol) {
                    maxCol = row.getLastCellNum();
                }
            }
            for (Row row : sheet) {
                List<String> cells = new ArrayList<>(Math.max(maxCol, 1));
                for (int c = 0; c < maxCol; c++) {
                    Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    if (cell == null) {
                        cells.add("");
                    } else if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                        LocalDate localDate = cell.getLocalDateTimeCellValue().toLocalDate();
                        cells.add(localDate.toString());
                    } else {
                        cells.add(formatter.formatCellValue(cell).trim());
                    }
                }
                rows.add(cells);
            }
            return rows;
        }
    }

    private List<List<String>> parseCsv(String text) {
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        char delimiter = detectCsvDelimiter(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder currentCell = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        currentCell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    currentCell.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == delimiter) {
                    currentRow.add(currentCell.toString());
                    currentCell.setLength(0);
                } else if (ch == '\r') {
                    currentRow.add(currentCell.toString());
                    currentCell.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                } else if (ch == '\n') {
                    currentRow.add(currentCell.toString());
                    currentCell.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else {
                    currentCell.append(ch);
                }
            }
        }
        if (currentCell.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(currentCell.toString());
            rows.add(currentRow);
        }
        return rows;
    }

    private char detectCsvDelimiter(String text) {
        int lineEnd = text.indexOf('\n');
        String firstLine = lineEnd >= 0 ? text.substring(0, lineEnd) : text;
        int commas = 0;
        int semicolons = 0;
        boolean inQuotes = false;
        for (int i = 0; i < firstLine.length(); i++) {
            char ch = firstLine.charAt(i);
            if (ch == '"') inQuotes = !inQuotes;
            else if (!inQuotes && ch == ',') commas++;
            else if (!inQuotes && ch == ';') semicolons++;
        }
        return semicolons > commas ? ';' : ',';
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public enum RowStatus { VALID, DUPLICATE, ERROR }

    public record ParsedSheetResponse(
            String filename,
            List<String> headers,
            List<List<String>> rows,
            Map<String, Integer> suggestedMapping
    ) { }

    public record ImportPreviewRow(
            int rowNumber,
            RowStatus status,
            String message,
            String firstName,
            String middleName,
            String lastName,
            String preferredName,
            String phone,
            String email,
            String address,
            String membershipNumber,
            LocalDate membershipDate,
            MemberService.BaptismStatus baptismStatus,
            LocalDate baptismDate
    ) { }

    public record ImportPreviewResponse(
            int totalRows,
            int validCount,
            int duplicateCount,
            int errorCount,
            List<ImportPreviewRow> rows
    ) { }

    public record ImportRowIssue(int rowNumber, RowStatus status, String message) { }

    public record ImportCommitResponse(
            String batchId,
            String filename,
            int importedCount,
            int skippedDuplicates,
            int errorCount,
            List<ImportRowIssue> rowErrors
    ) { }

    public record ImportBatchSummary(
            String id,
            String filename,
            int importedCount,
            int skippedCount,
            String status,
            Instant createdAt,
            Instant undoneAt
    ) { }

    public record UndoBatchResponse(String batchId, int removedCount, String status) { }

    private record EvaluatedRow(ImportPreviewRow preview) { }
    private record EvaluationResult(List<EvaluatedRow> rows) { }
}
