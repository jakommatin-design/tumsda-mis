package org.tumsda.tdcmis.giving;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MpesaImportService {
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Pattern PHONE_PREFIX = Pattern.compile("^(\\+?254\\d{9}|0[17]\\d{8})(?:\\s*[-–:]\\s*|\\s+)(.+)$");
    private static final List<DateTimeFormatter> DATETIME_FORMATTERS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
            DateTimeFormatter.ofPattern("d/M/yyyy H:mm:ss"),
            DateTimeFormatter.ofPattern("d/M/yyyy H:mm"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
    );
    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    );

    private final JdbcTemplate jdbcTemplate;
    private final ContributionService contributionService;

    public MpesaImportService(JdbcTemplate jdbcTemplate, ContributionService contributionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.contributionService = contributionService;
    }

    @Transactional
    public MpesaImportResponse importCsv(AppPrincipal principal, MultipartFile file, String remoteIp) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose an M-Pesa CSV statement file to upload");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(BAD_REQUEST, "M-Pesa CSV file must be 5 MB or smaller");
        }
        String text;
        try {
            text = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new ResponseStatusException(BAD_REQUEST, "Could not read M-Pesa CSV file");
        }

        List<List<String>> allRows = parseCsv(text);
        int headerIndex = findHeaderRowIndex(allRows);
        if (headerIndex < 0) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Could not find M-Pesa statement headers (Receipt No. and Paid In / Amount)");
        }

        List<String> headers = allRows.get(headerIndex);
        Map<String, Integer> cols = mapColumns(headers);
        Integer receiptCol = cols.get("receipt");
        Integer amountCol = cols.get("paidIn");
        if (receiptCol == null || amountCol == null) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "The statement must include Receipt No. and Paid In / Amount columns");
        }

        String batchId = UUID.randomUUID().toString();
        int imported = 0;
        int autoMatched = 0;
        int skipped = 0;

        for (int r = headerIndex + 1; r < allRows.size(); r++) {
            List<String> row = allRows.get(r);
            String receiptNo = cell(row, receiptCol).toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
            if (receiptNo.isEmpty()) continue;

            String status = cols.containsKey("status") ? cell(row, cols.get("status")) : "";
            if (!status.isEmpty() && !status.equalsIgnoreCase("Completed") && !status.equalsIgnoreCase("Success")) {
                skipped++;
                continue;
            }

            BigDecimal paidIn = parseAmount(cell(row, amountCol));
            if (paidIn == null || paidIn.signum() <= 0) {
                skipped++;
                continue;
            }

            Integer exists = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM mpesa_statement_lines WHERE church_id = ? AND receipt_no = ?
                    """, Integer.class, principal.churchId(), receiptNo);
            if (exists != null && exists > 0) {
                skipped++;
                continue;
            }

            String completedAt = cols.containsKey("time") ? cell(row, cols.get("time")) : "";
            LocalDate receivedOn = parseDateFlexible(completedAt);
            if (receivedOn == null) receivedOn = LocalDate.now();

            String details = cols.containsKey("details") ? cell(row, cols.get("details")) : "";
            String partyRaw = cols.containsKey("party") ? cell(row, cols.get("party")) : "";
            ParsedParty party = parseParty(partyRaw, details);

            List<String> exactMatches = jdbcTemplate.query("""
                    SELECT c.id FROM contributions c
                    WHERE c.church_id = ? AND c.method = 'MOBILE_MONEY' AND UPPER(c.reference) = ?
                      AND c.entry_type = 'RECEIPT'
                      AND NOT EXISTS (
                          SELECT 1 FROM contributions rev
                          WHERE rev.church_id = c.church_id AND rev.reversal_of_sequence_id = c.sequence_id
                      )
                    LIMIT 1
                    """, (rs, rowNum) -> rs.getString("id"), principal.churchId(), receiptNo);

            String matchedId = exactMatches.isEmpty() ? null : exactMatches.getFirst();
            String matchStatus = matchedId != null ? "MATCHED" : "UNMATCHED";
            if (matchedId != null) autoMatched++;

            jdbcTemplate.update("""
                    INSERT INTO mpesa_statement_lines
                        (id, church_id, import_batch_id, receipt_no, received_on, completed_at, details,
                         payer_name, payer_phone, amount, currency, match_status, matched_contribution_id, imported_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'KES', ?, ?, ?)
                    """, UUID.randomUUID().toString(), principal.churchId(), batchId, limit(receiptNo, 40),
                    Date.valueOf(receivedOn), limit(completedAt, 60), limit(details, 500),
                    limit(party.name(), 200), limit(party.phone(), 50), paidIn, matchStatus, matchedId, principal.id());
            imported++;
        }

        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'MPESA_STATEMENT_IMPORTED', 'MPESA_BATCH', ?, ?)
                """, principal.churchId(), principal.id(), batchId, remoteIp);

        return new MpesaImportResponse(batchId, imported, autoMatched, skipped);
    }

    public List<MpesaLineRecord> listLines(AppPrincipal principal, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT l.id, l.receipt_no, l.received_on, l.completed_at, l.details, l.payer_name, l.payer_phone,
                       l.amount, l.currency, l.match_status, l.matched_contribution_id, l.created_at,
                       c.donor_name AS matched_donor, c.fund AS matched_fund
                FROM mpesa_statement_lines l
                LEFT JOIN contributions c ON c.church_id = l.church_id AND c.id = l.matched_contribution_id
                WHERE l.church_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(principal.churchId());
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND l.match_status = ?");
            params.add(status.trim().toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY l.received_on DESC, l.created_at DESC LIMIT 300");

        List<MpesaLineRecord> lines = jdbcTemplate.query(sql.toString(), (rs, row) -> new MpesaLineRecord(
                rs.getString("id"),
                rs.getString("receipt_no"),
                rs.getDate("received_on").toLocalDate(),
                rs.getString("completed_at"),
                rs.getString("details"),
                rs.getString("payer_name"),
                rs.getString("payer_phone"),
                rs.getBigDecimal("amount").toPlainString(),
                rs.getString("currency"),
                rs.getString("match_status"),
                rs.getString("matched_contribution_id"),
                rs.getString("matched_donor"),
                rs.getString("matched_fund"),
                null,
                null,
                rs.getTimestamp("created_at").toInstant()
        ), params.toArray());

        List<MpesaLineRecord> enriched = new ArrayList<>(lines.size());
        for (MpesaLineRecord line : lines) {
            if (!"UNMATCHED".equals(line.matchStatus())) {
                enriched.add(line);
                continue;
            }
            List<SuggestedMatch> suggestions = jdbcTemplate.query("""
                    SELECT c.id, c.donor_name, c.fund, c.received_on
                    FROM contributions c
                    WHERE c.church_id = ? AND c.entry_type = 'RECEIPT'
                      AND c.amount = ? AND c.received_on BETWEEN ? AND ?
                      AND NOT EXISTS (
                          SELECT 1 FROM contributions r WHERE r.church_id = c.church_id AND r.reversal_of_sequence_id = c.sequence_id
                      )
                      AND NOT EXISTS (
                          SELECT 1 FROM mpesa_statement_lines m WHERE m.church_id = c.church_id AND m.matched_contribution_id = c.id
                      )
                    ORDER BY ABS(DATEDIFF(c.received_on, ?)) ASC LIMIT 1
                    """, (rs, row) -> new SuggestedMatch(
                    rs.getString("id"),
                    (rs.getString("donor_name") == null ? "Unspecified giver" : rs.getString("donor_name"))
                            + " · " + rs.getString("fund") + " (" + rs.getDate("received_on").toLocalDate() + ")"
            ), principal.churchId(), new BigDecimal(line.amount()),
                    Date.valueOf(line.receivedOn().minusDays(1)),
                    Date.valueOf(line.receivedOn().plusDays(1)),
                    Date.valueOf(line.receivedOn()));
            SuggestedMatch suggestion = suggestions.isEmpty() ? null : suggestions.getFirst();
            enriched.add(new MpesaLineRecord(
                    line.id(), line.receiptNo(), line.receivedOn(), line.completedAt(), line.details(),
                    line.payerName(), line.payerPhone(), line.amount(), line.currency(), line.matchStatus(),
                    line.matchedContributionId(), line.matchedDonor(), line.matchedFund(),
                    suggestion == null ? null : suggestion.id(),
                    suggestion == null ? null : suggestion.label(),
                    line.createdAt()));
        }
        return enriched;
    }

    @Transactional
    public MpesaLineRecord matchLine(AppPrincipal principal, String lineId, MatchLineRequest request, String remoteIp) {
        List<MpesaLineRecord> found = listLines(principal, "ALL").stream().filter(l -> l.id().equals(lineId)).toList();
        if (found.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "M-Pesa line not found");
        }
        MpesaLineRecord line = found.getFirst();
        if ("MATCHED".equals(line.matchStatus())) {
            throw new ResponseStatusException(CONFLICT, "This M-Pesa transaction is already matched");
        }

        String contributionId;
        if (request.contributionId() != null && !request.contributionId().isBlank()) {
            ContributionService.ContributionRecord existing = contributionService.getById(principal, request.contributionId().trim());
            contributionId = existing.id();
        } else {
            String fund = (request.fund() == null || request.fund().isBlank()) ? "Tithe" : request.fund().trim();
            String donorName = (request.donorName() != null && !request.donorName().isBlank())
                    ? request.donorName().trim()
                    : line.payerName();
            ContributionService.ContributionRecord created = contributionService.create(
                    principal,
                    new ContributionService.CreateContributionRequest(
                            donorName,
                            fund,
                            line.receivedOn(),
                            new BigDecimal(line.amount()),
                            line.currency(),
                            ContributionMethod.MOBILE_MONEY,
                            line.receiptNo(),
                            request.notes() == null || request.notes().isBlank() ? line.details() : request.notes(),
                            request.memberId(),
                            "mpesa-line-" + line.id()
                    ),
                    remoteIp);
            contributionId = created.id();
        }

        jdbcTemplate.update("""
                UPDATE mpesa_statement_lines
                SET match_status = 'MATCHED', matched_contribution_id = ?
                WHERE id = ? AND church_id = ?
                """, contributionId, lineId, principal.churchId());
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'MPESA_LINE_MATCHED', 'MPESA_LINE', ?, ?)
                """, principal.churchId(), principal.id(), lineId, remoteIp);

        return listLines(principal, "ALL").stream().filter(l -> l.id().equals(lineId)).findFirst().orElseThrow();
    }

    @Transactional
    public MpesaLineRecord ignoreLine(AppPrincipal principal, String lineId, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE mpesa_statement_lines
                SET match_status = 'IGNORED'
                WHERE id = ? AND church_id = ? AND match_status = 'UNMATCHED'
                """, lineId, principal.churchId());
        if (updated == 0) {
            boolean exists = listLines(principal, "ALL").stream().anyMatch(l -> l.id().equals(lineId));
            if (!exists) throw new ResponseStatusException(NOT_FOUND, "M-Pesa line not found");
            throw new ResponseStatusException(CONFLICT, "Only unmatched lines can be ignored");
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'MPESA_LINE_IGNORED', 'MPESA_LINE', ?, ?)
                """, principal.churchId(), principal.id(), lineId, remoteIp);
        return listLines(principal, "ALL").stream().filter(l -> l.id().equals(lineId)).findFirst().orElseThrow();
    }

    private int findHeaderRowIndex(List<List<String>> rows) {
        for (int i = 0; i < Math.min(rows.size(), 25); i++) {
            List<String> row = rows.get(i);
            String joined = String.join(" ", row).toLowerCase(Locale.ROOT);
            if ((joined.contains("receipt") || joined.contains("transaction id") || joined.contains("ref"))
                    && (joined.contains("paid in") || joined.contains("credit") || joined.contains("amount"))) {
                return i;
            }
        }
        return -1;
    }

    private Map<String, Integer> mapColumns(List<String> headers) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
            if (!map.containsKey("receipt") && (h.contains("receipt") || h.equals("transaction id") || h.equals("reference"))) {
                map.put("receipt", i);
            } else if (!map.containsKey("time") && (h.contains("completion") || h.contains("time") || h.contains("date"))) {
                map.put("time", i);
            } else if (!map.containsKey("details") && (h.contains("details") || h.contains("description"))) {
                map.put("details", i);
            } else if (!map.containsKey("status") && h.contains("status")) {
                map.put("status", i);
            } else if (!map.containsKey("paidIn") && (h.contains("paid in") || h.equals("credit") || h.equals("amount"))) {
                map.put("paidIn", i);
            } else if (!map.containsKey("party") && (h.contains("other party") || h.contains("sender") || h.contains("name"))) {
                map.put("party", i);
            }
        }
        return map;
    }

    private ParsedParty parseParty(String partyRaw, String details) {
        String source = (partyRaw != null && !partyRaw.isBlank()) ? partyRaw.trim() : details.trim();
        if (source.isBlank()) return new ParsedParty("", "");
        Matcher matcher = PHONE_PREFIX.matcher(source);
        if (matcher.find()) {
            return new ParsedParty(matcher.group(2).trim(), matcher.group(1).trim());
        }
        return new ParsedParty(source, "");
    }

    private BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.replace(",", "").replace("KES", "").trim();
        try {
            return new BigDecimal(clean).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private LocalDate parseDateFlexible(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        for (DateTimeFormatter fmt : DATETIME_FORMATTERS) {
            try {
                return LocalDateTime.parse(clean, fmt).toLocalDate();
            } catch (DateTimeParseException ignored) { }
        }
        for (DateTimeFormatter fmt : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(clean, fmt);
            } catch (DateTimeParseException ignored) { }
        }
        if (clean.length() >= 10) {
            try {
                return LocalDate.parse(clean.substring(0, 10));
            } catch (DateTimeParseException ignored) { }
        }
        return null;
    }

    private List<List<String>> parseCsv(String text) {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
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
            } else if (ch == '"') {
                inQuotes = true;
            } else if (ch == ',') {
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
        if (currentCell.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(currentCell.toString());
            rows.add(currentRow);
        }
        return rows;
    }

    private String cell(List<String> row, int col) {
        return col >= 0 && col < row.size() && row.get(col) != null ? row.get(col).trim() : "";
    }

    private String limit(String value, int maxLen) {
        if (value == null || value.isBlank()) return null;
        String clean = value.trim();
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }

    private record ParsedParty(String name, String phone) { }
    private record SuggestedMatch(String id, String label) { }

    public record MatchLineRequest(String contributionId, String fund, String memberId, String donorName, String notes) { }

    public record MpesaImportResponse(String batchId, int importedCount, int autoMatchedCount, int skippedCount) { }

    public record MpesaLineRecord(
            String id,
            String receiptNo,
            LocalDate receivedOn,
            String completedAt,
            String details,
            String payerName,
            String payerPhone,
            String amount,
            String currency,
            String matchStatus,
            String matchedContributionId,
            String matchedDonor,
            String matchedFund,
            String suggestedContributionId,
            String suggestedLabel,
            Instant createdAt
    ) { }
}
