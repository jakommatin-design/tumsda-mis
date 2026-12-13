package org.tumsda.tdcmis.giving;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.operations.FinancePostingService;
import org.tumsda.tdcmis.operations.PeriodControlService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class ContributionService {
    private static final Pattern MPESA_REF_PATTERN = Pattern.compile("^[A-Z0-9]{8,12}$");

    private final JdbcTemplate jdbcTemplate;
    private final FinancePostingService financePostingService;
    private final PeriodControlService periodControlService;

    public ContributionService(JdbcTemplate jdbcTemplate, FinancePostingService financePostingService) {
        this(jdbcTemplate, financePostingService, new PeriodControlService(jdbcTemplate));
    }

    @Autowired
    public ContributionService(
            JdbcTemplate jdbcTemplate,
            FinancePostingService financePostingService,
            PeriodControlService periodControlService) {
        this.jdbcTemplate = jdbcTemplate;
        this.financePostingService = financePostingService;
        this.periodControlService = periodControlService;
    }

    public ContributionPage search(AppPrincipal principal, LocalDate from, LocalDate to, Long beforeId, int limit) {
        StringBuilder sql = new StringBuilder(selectContributions()).append(" WHERE c.church_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());
        appendDateFilters(sql, parameters, from, to);
        if (beforeId != null) {
            sql.append(" AND c.sequence_id < ?");
            parameters.add(beforeId);
        }
        sql.append(" ORDER BY c.sequence_id DESC LIMIT ?");
        parameters.add(limit + 1);

        List<StoredContribution> rows = jdbcTemplate.query(sql.toString(), (result, row) -> new StoredContribution(
                result.getLong("sequence_id"),
                new ContributionRecord(
                        result.getString("id"), result.getString("donor_name"), result.getString("fund"),
                        result.getDate("received_on").toLocalDate(), result.getBigDecimal("amount").toPlainString(),
                        result.getString("currency"), result.getString("method"), result.getString("reference"),
                        result.getString("notes"), result.getString("entry_type"), result.getString("reversal_of_id"),
                        result.getString("reversal_reason"), result.getString("reversed_by_id") != null,
                        result.getTimestamp("created_at").toInstant(),
                        result.getString("member_id"), result.getString("idempotency_key"), result.getString("ministry_id"))), parameters.toArray());

        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, limit));
        }
        Long nextBeforeId = hasMore ? rows.getLast().sequenceId() : null;
        return new ContributionPage(rows.stream().map(StoredContribution::record).toList(), nextBeforeId);
    }

    public List<ContributionSummary> summarize(AppPrincipal principal, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("""
                SELECT currency,
                       SUM(CASE WHEN entry_type = 'RECEIPT' THEN amount ELSE 0 END) AS gross_received,
                       SUM(CASE WHEN entry_type = 'REVERSAL' THEN -amount ELSE 0 END) AS reversed_amount,
                       SUM(amount) AS net_amount,
                       COUNT(*) AS entry_count
                FROM contributions c WHERE c.church_id = ?
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());
        appendDateFilters(sql, parameters, from, to);
        sql.append(" GROUP BY currency ORDER BY currency");
        return jdbcTemplate.query(sql.toString(), (result, row) -> new ContributionSummary(
                result.getString("currency"), result.getBigDecimal("gross_received").toPlainString(),
                result.getBigDecimal("reversed_amount").toPlainString(), result.getBigDecimal("net_amount").toPlainString(),
                result.getLong("entry_count")), parameters.toArray());
    }

    @Transactional
    public ContributionRecord create(AppPrincipal principal, CreateContributionRequest request, String remoteIp) {
        String idempotencyKey = nullable(request.idempotencyKey());
        if (idempotencyKey != null) {
            List<ContributionRecord> existing = findByIdempotencyKey(principal.churchId(), idempotencyKey);
            if (!existing.isEmpty()) {
                return existing.getFirst();
            }
        }

        periodControlService.assertOpenPeriod(principal.churchId(), request.receivedOn());

        String memberId = nullable(request.memberId());
        String donorName = nullable(request.donorName());
        if (memberId != null) {
            List<String> memberNames = jdbcTemplate.query("""
                    SELECT CONCAT(first_name, ' ', last_name) AS full_name
                    FROM people WHERE church_id = ? AND id = ? AND active = TRUE
                    """, (rs, row) -> rs.getString("full_name"), principal.churchId(), memberId);
            if (memberNames.isEmpty()) {
                throw new ResponseStatusException(NOT_FOUND, "Selected member was not found");
            }
            if (donorName == null) {
                donorName = memberNames.getFirst();
            }
        }

        String normalizedReference = nullable(request.reference());
        if (request.method() == ContributionMethod.MOBILE_MONEY) {
            if (normalizedReference == null) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "M-Pesa reference code is required (8-12 letters/digits, e.g. UB12XYZ890)");
            }
            normalizedReference = normalizedReference.toUpperCase(Locale.ROOT);
            if (!MPESA_REF_PATTERN.matcher(normalizedReference).matches()) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "M-Pesa reference must be 8-12 letters/digits without spaces");
            }
            ReferenceCheckResult dupCheck = inspectReference(principal.churchId(), ContributionMethod.MOBILE_MONEY, normalizedReference);
            if (dupCheck.duplicate()) {
                throw new ResponseStatusException(CONFLICT,
                        "M-Pesa reference " + normalizedReference + " is already recorded on " + dupCheck.existingDate());
            }
        }

        String id = UUID.randomUUID().toString();
        Instant createdAt = Instant.now();
        BigDecimal amount = request.amount().setScale(2, RoundingMode.UNNECESSARY);
        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        try {
            jdbcTemplate.update("""
                    INSERT INTO contributions (id, church_id, donor_name, member_id, ministry_id, fund, received_on, amount, currency, method,
                        reference, notes, entry_type, idempotency_key, created_by_user_id, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'RECEIPT', ?, ?, ?)
                    """, id, principal.churchId(), donorName, memberId, nullable(request.ministryId()), request.fund().trim(),
                    Date.valueOf(request.receivedOn()), amount, currency, request.method().name(), normalizedReference,
                    nullable(request.notes()), idempotencyKey, principal.id(), Timestamp.from(createdAt));
        } catch (DuplicateKeyException exception) {
            if (idempotencyKey != null) {
                List<ContributionRecord> existing = findByIdempotencyKey(principal.churchId(), idempotencyKey);
                if (!existing.isEmpty()) {
                    return existing.getFirst();
                }
            }
            throw new ResponseStatusException(CONFLICT, "Duplicate contribution submission detected");
        }
        financePostingService.postContribution(principal, id, request.fund().trim(), request.method(), currency,
                request.receivedOn(), amount, normalizedReference, remoteIp);
        writeAudit(principal, "CONTRIBUTION_RECORDED", id, remoteIp);
        return new ContributionRecord(id, donorName, request.fund().trim(), request.receivedOn(),
                amount.toPlainString(), currency, request.method().name(), normalizedReference,
                nullable(request.notes()), "RECEIPT", null, null, false, createdAt, memberId, idempotencyKey, nullable(request.ministryId()));
    }

    @Transactional
    public List<ContributionRecord> createBatch(
            AppPrincipal principal, List<CreateContributionRequest> requests, String remoteIp) {
        if (requests == null || requests.isEmpty() || requests.size() > 50) {
            throw new ResponseStatusException(BAD_REQUEST, "Batch entry accepts between 1 and 50 contributions");
        }
        List<ContributionRecord> saved = new ArrayList<>(requests.size());
        for (CreateContributionRequest item : requests) {
            saved.add(create(principal, item, remoteIp));
        }
        return saved;
    }

    public ReferenceCheckResult checkReference(AppPrincipal principal, ContributionMethod method, String reference) {
        return inspectReference(principal.churchId(), method, reference);
    }

    public ContributionRecord getById(AppPrincipal principal, String contributionId) {
        List<ContributionRecord> rows = jdbcTemplate.query(
                selectContributions() + " WHERE c.church_id = ? AND c.id = ?",
                (result, row) -> new ContributionRecord(
                        result.getString("id"), result.getString("donor_name"), result.getString("fund"),
                        result.getDate("received_on").toLocalDate(), result.getBigDecimal("amount").toPlainString(),
                        result.getString("currency"), result.getString("method"), result.getString("reference"),
                        result.getString("notes"), result.getString("entry_type"), result.getString("reversal_of_id"),
                        result.getString("reversal_reason"), result.getString("reversed_by_id") != null,
                        result.getTimestamp("created_at").toInstant(),
                        result.getString("member_id"), result.getString("idempotency_key"), result.getString("ministry_id")),
                principal.churchId(), contributionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Contribution not found");
        }
        return rows.getFirst();
    }

    public AnnualStatementResponse memberStatement(
            AppPrincipal principal, int year, String memberId, String donorName) {
        if (year < 2000 || year > 2100) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid statement year");
        }
        String cleanMemberId = nullable(memberId);
        String cleanDonor = nullable(donorName);
        if (cleanMemberId == null && cleanDonor == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a member or enter a donor name for the statement");
        }
        String resolvedName = cleanDonor;
        String membershipNumber = null;
        if (cleanMemberId != null) {
            List<MemberInfo> members = jdbcTemplate.query("""
                    SELECT p.first_name, p.middle_name, p.last_name,
                           (SELECT m.membership_number FROM memberships m
                            WHERE m.church_id = p.church_id AND m.person_id = p.id
                            ORDER BY m.updated_at DESC, m.id DESC LIMIT 1) AS membership_number
                    FROM people p WHERE p.church_id = ? AND p.id = ?
                    """, (rs, row) -> new MemberInfo(
                    String.join(" ", java.util.Arrays.stream(new String[]{
                            rs.getString("first_name"), rs.getString("middle_name"), rs.getString("last_name")
                    }).filter(part -> part != null && !part.isBlank()).toList()),
                    rs.getString("membership_number")
            ), principal.churchId(), cleanMemberId);
            if (members.isEmpty()) {
                throw new ResponseStatusException(NOT_FOUND, "Member not found");
            }
            resolvedName = members.getFirst().fullName();
            membershipNumber = members.getFirst().membershipNumber();
        }

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        StringBuilder sql = new StringBuilder(selectContributions())
                .append(" WHERE c.church_id = ? AND c.received_on >= ? AND c.received_on <= ?");
        List<Object> params = new ArrayList<>();
        params.add(principal.churchId());
        params.add(Date.valueOf(start));
        params.add(Date.valueOf(end));
        if (cleanMemberId != null) {
            sql.append(" AND (c.member_id = ? OR LOWER(TRIM(COALESCE(c.donor_name, ''))) = LOWER(TRIM(?)))");
            params.add(cleanMemberId);
            params.add(resolvedName);
        } else {
            sql.append(" AND LOWER(TRIM(COALESCE(c.donor_name, ''))) = LOWER(TRIM(?))");
            params.add(resolvedName);
        }
        sql.append(" ORDER BY c.received_on ASC, c.sequence_id ASC");

        List<ContributionRecord> records = jdbcTemplate.query(sql.toString(), (result, row) -> new ContributionRecord(
                result.getString("id"), result.getString("donor_name"), result.getString("fund"),
                result.getDate("received_on").toLocalDate(), result.getBigDecimal("amount").toPlainString(),
                result.getString("currency"), result.getString("method"), result.getString("reference"),
                result.getString("notes"), result.getString("entry_type"), result.getString("reversal_of_id"),
                result.getString("reversal_reason"), result.getString("reversed_by_id") != null,
                result.getTimestamp("created_at").toInstant(),
                result.getString("member_id"), result.getString("idempotency_key")), params.toArray());

        Map<String, StatementFundAccumulator> byFund = new LinkedHashMap<>();
        BigDecimal grossReceived = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal reversedAmount = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        String currency = records.isEmpty() ? churchCurrency(principal.churchId()) : records.getFirst().currency();

        for (ContributionRecord record : records) {
            BigDecimal amt = new BigDecimal(record.amount());
            StatementFundAccumulator acc = byFund.computeIfAbsent(
                    record.fund(), ignored -> new StatementFundAccumulator());
            if ("RECEIPT".equals(record.entryType())) {
                grossReceived = grossReceived.add(amt);
                acc.gross = acc.gross.add(amt);
            } else {
                reversedAmount = reversedAmount.add(amt.negate());
                acc.reversed = acc.reversed.add(amt.negate());
            }
            acc.net = acc.net.add(amt);
            acc.count++;
        }

        List<StatementFundTotal> fundTotals = byFund.entrySet().stream()
                .map(entry -> new StatementFundTotal(
                        entry.getKey(),
                        entry.getValue().count,
                        entry.getValue().gross.toPlainString(),
                        entry.getValue().reversed.toPlainString(),
                        entry.getValue().net.toPlainString()))
                .toList();

        return new AnnualStatementResponse(
                year,
                resolvedName,
                membershipNumber,
                currency,
                grossReceived.toPlainString(),
                reversedAmount.toPlainString(),
                grossReceived.subtract(reversedAmount).toPlainString(),
                fundTotals,
                records
        );
    }

    @Transactional
    public ContributionRecord reverse(
            AppPrincipal principal, String contributionId, String reason, LocalDate reversalDate, String remoteIp) {
        List<OriginalContribution> originals = jdbcTemplate.query("""
                SELECT sequence_id, id, donor_name, fund, received_on, amount, currency, method, reference, entry_type
                FROM contributions
                WHERE id = ? AND church_id = ?
                FOR UPDATE
                """, (result, row) -> new OriginalContribution(
                result.getLong("sequence_id"), result.getString("id"), result.getString("donor_name"),
                result.getString("fund"), result.getDate("received_on").toLocalDate(), result.getBigDecimal("amount"),
                result.getString("currency"), result.getString("method"), result.getString("reference"),
                result.getString("entry_type")), contributionId, principal.churchId());
        if (originals.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Contribution not found");
        }
        OriginalContribution original = originals.getFirst();
        if (!"RECEIPT".equals(original.entryType())) {
            throw new ResponseStatusException(CONFLICT, "A reversal entry cannot itself be reversed");
        }
        if (reversalDate.isBefore(original.receivedOn())) {
            throw new ResponseStatusException(BAD_REQUEST, "Reversal date cannot be before the original receipt date");
        }
        periodControlService.assertOpenPeriod(principal.churchId(), reversalDate);
        Integer existingReversals = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM contributions
                WHERE church_id = ? AND reversal_of_sequence_id = ?
                """, Integer.class, principal.churchId(), original.sequenceId());
        if (existingReversals != null && existingReversals > 0) {
            throw new ResponseStatusException(CONFLICT, "This contribution has already been reversed");
        }

        String id = UUID.randomUUID().toString();
        String normalizedReason = reason.trim();
        Instant createdAt = Instant.now();
        try {
            jdbcTemplate.update("""
                    INSERT INTO contributions (id, church_id, donor_name, fund, received_on, amount, currency, method,
                        reference, entry_type, reversal_of_sequence_id, reversal_reason, created_by_user_id, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'REVERSAL', ?, ?, ?, ?)
                    """, id, principal.churchId(), original.donorName(), original.fund(), Date.valueOf(reversalDate),
                    original.amount().negate(), original.currency(), original.method(), original.reference(),
                    original.sequenceId(), normalizedReason, principal.id(), Timestamp.from(createdAt));
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "This contribution has already been reversed");
        }
        financePostingService.reverseContribution(principal, original.id(), id, reversalDate, normalizedReason, remoteIp);
        writeAudit(principal, "CONTRIBUTION_REVERSED", id, remoteIp);
        return new ContributionRecord(id, original.donorName(), original.fund(), reversalDate,
                original.amount().negate().toPlainString(), original.currency(), original.method(), original.reference(),
                null, "REVERSAL", original.id(), normalizedReason, false, createdAt);
    }

    private String selectContributions() {
        return """
                SELECT c.sequence_id, c.id, c.donor_name, c.member_id, c.idempotency_key, c.ministry_id, c.fund, c.received_on,
                       c.amount, c.currency, c.method, c.reference, c.notes, c.entry_type, c.reversal_reason, c.created_at,
                       original.id AS reversal_of_id, reversal.id AS reversed_by_id
                FROM contributions c
                LEFT JOIN contributions original
                    ON original.church_id = c.church_id AND original.sequence_id = c.reversal_of_sequence_id
                LEFT JOIN contributions reversal
                    ON reversal.church_id = c.church_id AND reversal.reversal_of_sequence_id = c.sequence_id
                """;
    }

    private List<ContributionRecord> findByIdempotencyKey(String churchId, String idempotencyKey) {
        return jdbcTemplate.query(
                selectContributions() + " WHERE c.church_id = ? AND c.idempotency_key = ? LIMIT 1",
                (result, row) -> new ContributionRecord(
                        result.getString("id"), result.getString("donor_name"), result.getString("fund"),
                        result.getDate("received_on").toLocalDate(), result.getBigDecimal("amount").toPlainString(),
                        result.getString("currency"), result.getString("method"), result.getString("reference"),
                        result.getString("notes"), result.getString("entry_type"), result.getString("reversal_of_id"),
                        result.getString("reversal_reason"), result.getString("reversed_by_id") != null,
                        result.getTimestamp("created_at").toInstant(),
                        result.getString("member_id"), result.getString("idempotency_key"), result.getString("ministry_id")),
                churchId, idempotencyKey);
    }

    private ReferenceCheckResult inspectReference(String churchId, ContributionMethod method, String reference) {
        String normalized = reference == null ? "" : reference.trim().toUpperCase(Locale.ROOT);
        boolean validFormat = method != ContributionMethod.MOBILE_MONEY || MPESA_REF_PATTERN.matcher(normalized).matches();
        if (normalized.isEmpty()) {
            return new ReferenceCheckResult(normalized, validFormat, false, null, null, null, null, null);
        }
        List<ReferenceCheckResult> hits = jdbcTemplate.query("""
                SELECT c.id, c.received_on, c.donor_name, c.amount, c.currency
                FROM contributions c
                WHERE c.church_id = ? AND c.method = ? AND UPPER(c.reference) = ?
                  AND c.entry_type = 'RECEIPT'
                  AND NOT EXISTS (
                      SELECT 1 FROM contributions r
                      WHERE r.church_id = c.church_id AND r.reversal_of_sequence_id = c.sequence_id
                  )
                LIMIT 1
                """, (rs, row) -> new ReferenceCheckResult(
                normalized,
                validFormat,
                true,
                rs.getString("id"),
                rs.getDate("received_on").toLocalDate(),
                rs.getString("donor_name"),
                rs.getBigDecimal("amount").toPlainString(),
                rs.getString("currency")
        ), churchId, method.name(), normalized);
        if (!hits.isEmpty()) {
            return hits.getFirst();
        }
        return new ReferenceCheckResult(normalized, validFormat, false, null, null, null, null, null);
    }

    private String churchCurrency(String churchId) {
        List<String> list = jdbcTemplate.query("SELECT default_currency FROM churches WHERE id = ?",
                (rs, row) -> rs.getString("default_currency"), churchId);
        return list.isEmpty() ? "KES" : list.getFirst();
    }

    private void appendDateFilters(StringBuilder sql, List<Object> parameters, LocalDate from, LocalDate to) {
        if (from != null) {
            sql.append(" AND c.received_on >= ?");
            parameters.add(Date.valueOf(from));
        }
        if (to != null) {
            sql.append(" AND c.received_on <= ?");
            parameters.add(Date.valueOf(to));
        }
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void writeAudit(AppPrincipal principal, String action, String contributionId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, 'CONTRIBUTION', ?, ?)
                """, principal.churchId(), principal.id(), action, contributionId, remoteIp);
    }

    private record StoredContribution(long sequenceId, ContributionRecord record) {
    }

    private record OriginalContribution(
            long sequenceId,
            String id,
            String donorName,
            String fund,
            LocalDate receivedOn,
            BigDecimal amount,
            String currency,
            String method,
            String reference,
            String entryType) {
    }

    public record CreateContributionRequest(
            String donorName,
            String fund,
            LocalDate receivedOn,
            BigDecimal amount,
            String currency,
            ContributionMethod method,
            String reference,
            String notes,
            String memberId,
            String idempotencyKey,
            String ministryId) {
        public CreateContributionRequest(
                String donorName, String fund, LocalDate receivedOn, BigDecimal amount,
                String currency, ContributionMethod method, String reference, String notes) {
            this(donorName, fund, receivedOn, amount, currency, method, reference, notes, null, null, null);
        }

        public CreateContributionRequest(
                String donorName, String fund, LocalDate receivedOn, BigDecimal amount,
                String currency, ContributionMethod method, String reference, String notes,
                String memberId, String idempotencyKey) {
            this(donorName, fund, receivedOn, amount, currency, method, reference, notes, memberId, idempotencyKey, null);
        }
    }

    public record ContributionRecord(
            String id,
            String donorName,
            String fund,
            LocalDate receivedOn,
            String amount,
            String currency,
            String method,
            String reference,
            String notes,
            String entryType,
            String reversalOfId,
            String reversalReason,
            boolean reversed,
            Instant createdAt,
            String memberId,
            String idempotencyKey,
            String ministryId) {
        public ContributionRecord(
                String id, String donorName, String fund, LocalDate receivedOn, String amount,
                String currency, String method, String reference, String notes, String entryType,
                String reversalOfId, String reversalReason, boolean reversed, Instant createdAt) {
            this(id, donorName, fund, receivedOn, amount, currency, method, reference, notes, entryType,
                    reversalOfId, reversalReason, reversed, createdAt, null, null, null);
        }

        public ContributionRecord(
                String id, String donorName, String fund, LocalDate receivedOn, String amount,
                String currency, String method, String reference, String notes, String entryType,
                String reversalOfId, String reversalReason, boolean reversed, Instant createdAt,
                String memberId, String idempotencyKey) {
            this(id, donorName, fund, receivedOn, amount, currency, method, reference, notes, entryType,
                    reversalOfId, reversalReason, reversed, createdAt, memberId, idempotencyKey, null);
        }
    }

    public record ReferenceCheckResult(
            String normalizedReference,
            boolean validFormat,
            boolean duplicate,
            String existingId,
            LocalDate existingDate,
            String existingDonor,
            String existingAmount,
            String existingCurrency) {
    }

    public record StatementFundTotal(
            String fund,
            long count,
            String grossReceived,
            String reversedAmount,
            String netAmount) {
    }

    public record AnnualStatementResponse(
            int year,
            String donorName,
            String membershipNumber,
            String currency,
            String grossReceived,
            String reversedAmount,
            String netAmount,
            List<StatementFundTotal> fundTotals,
            List<ContributionRecord> records) {
    }

    private record MemberInfo(String fullName, String membershipNumber) { }

    private static final class StatementFundAccumulator {
        long count = 0;
        BigDecimal gross = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal reversed = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal net = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    }

    public record ContributionPage(List<ContributionRecord> records, Long nextBeforeId) {
    }

    public record ContributionSummary(
            String currency,
            String grossReceived,
            String reversedAmount,
            String netAmount,
            long entryCount) {
    }
}