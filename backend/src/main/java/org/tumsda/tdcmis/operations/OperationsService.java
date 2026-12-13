package org.tumsda.tdcmis.operations;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;
import org.tumsda.tdcmis.members.CloudinaryPhotoService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class OperationsService {
    private static final ObjectMapper CMS_JSON = new ObjectMapper();
    private static final TypeReference<List<CmsSection>> CMS_SECTIONS_TYPE = new TypeReference<>() { };
    private final JdbcTemplate jdbcTemplate;
    private final FinancePostingService financePostingService;
    private final CloudinaryPhotoService photoService;
    private final PeriodControlService periodControlService;
    private final MinistryStructureService ministryStructureService;

    public OperationsService(JdbcTemplate jdbcTemplate, FinancePostingService financePostingService,
                             CloudinaryPhotoService photoService) {
        this(jdbcTemplate, financePostingService, photoService, new PeriodControlService(jdbcTemplate),
                new MinistryStructureService(jdbcTemplate));
    }

    @Autowired
    public OperationsService(JdbcTemplate jdbcTemplate, FinancePostingService financePostingService,
                             CloudinaryPhotoService photoService, PeriodControlService periodControlService,
                             MinistryStructureService ministryStructureService) {
        this.jdbcTemplate = jdbcTemplate;
        this.financePostingService = financePostingService;
        this.photoService = photoService;
        this.periodControlService = periodControlService;
        this.ministryStructureService = ministryStructureService;
    }

    public List<FinancePostingService.SourceAccountMapping> sourceMappings(AppPrincipal principal) {
        return financePostingService.mappings(principal);
    }

    public FinancePostingService.SourceAccountMapping setSourceMapping(
            AppPrincipal principal, FinancePostingService.MappingRequest request, String remoteIp) {
        return financePostingService.setMapping(principal, request, remoteIp);
    }

    public FinancePostingService.StandardTemplateResult applyStandardChurchTemplate(
            AppPrincipal principal, String remoteIp) {
        return financePostingService.applyStandardTemplate(principal, remoteIp);
    }

    public List<AccountRecord> accounts(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT id, account_code, name, category, active, created_at
                FROM chart_accounts WHERE church_id = ? ORDER BY account_code
                """, (result, row) -> new AccountRecord(result.getString("id"), result.getString("account_code"),
                result.getString("name"), result.getString("category"), result.getBoolean("active"),
                result.getTimestamp("created_at").toInstant()), principal.churchId());
    }

    @Transactional
    public AccountRecord createAccount(AppPrincipal principal, AccountRequest request, String remoteIp) {
        String id = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO chart_accounts (id, church_id, account_code, name, category, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.code().trim(), request.name().trim(),
                    request.category().name(), principal.id());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "That account code is already in use");
        }
        writeAudit(principal, "ACCOUNT_CREATED", "ACCOUNT", id, remoteIp);
        return accounts(principal).stream().filter(account -> account.id().equals(id)).findFirst().orElseThrow();
    }

    public List<JournalRecord> journals(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT j.id, j.entry_date, j.currency, j.reference, j.description, j.status, j.created_at,
                       COALESCE(SUM(l.debit), 0) AS debit_total, COALESCE(SUM(l.credit), 0) AS credit_total,
                       COUNT(l.id) AS line_count
                FROM journal_entries j LEFT JOIN journal_lines l
                  ON l.church_id = j.church_id AND l.journal_sequence_id = j.sequence_id
                WHERE j.church_id = ?
                GROUP BY j.sequence_id, j.id, j.entry_date, j.currency, j.reference, j.description, j.status, j.created_at
                ORDER BY j.entry_date DESC, j.sequence_id DESC LIMIT 200
                """, (result, row) -> new JournalRecord(result.getString("id"),
                result.getDate("entry_date").toLocalDate(), result.getString("currency"), result.getString("reference"),
                result.getString("description"), result.getString("status"),
                result.getBigDecimal("debit_total").toPlainString(), result.getBigDecimal("credit_total").toPlainString(),
                result.getLong("line_count"), result.getTimestamp("created_at").toInstant()), principal.churchId());
    }

    @Transactional
    public JournalRecord createJournal(AppPrincipal principal, JournalRequest request, String remoteIp) {
        if (request.lines() == null || request.lines().size() < 2 || request.lines().size() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A journal must contain between 2 and 100 lines");
        }
        if (request.currency() == null || !request.currency().matches("[A-Z]{3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Journal currency must be a three-letter uppercase code");
        }
        for (JournalLineRequest line : request.lines()) {
            if (line.debit() == null || line.credit() == null || line.debit().signum() < 0 || line.credit().signum() < 0
                    || line.debit().signum() == line.credit().signum()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each journal line must have either a positive debit or a positive credit");
            }
            try {
                line.debit().setScale(2, RoundingMode.UNNECESSARY);
                line.credit().setScale(2, RoundingMode.UNNECESSARY);
            } catch (ArithmeticException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Journal amounts may have at most two decimal places");
            }
        }
        periodControlService.assertOpenPeriod(principal.churchId(), request.entryDate());

        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO journal_entries (id, church_id, entry_date, currency, reference, description, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), Date.valueOf(request.entryDate()), request.currency(), nullable(request.reference()),
                request.description().trim(), principal.id());
        Long sequenceId = jdbcTemplate.queryForObject(
                "SELECT sequence_id FROM journal_entries WHERE id = ? AND church_id = ?", Long.class, id, principal.churchId());
        for (int index = 0; index < request.lines().size(); index++) {
            JournalLineRequest line = request.lines().get(index);
            ensureAccount(principal.churchId(), line.accountId());
            jdbcTemplate.update("""
                    INSERT INTO journal_lines (id, church_id, journal_sequence_id, account_id, line_number, description, debit, credit)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID().toString(), principal.churchId(), sequenceId, line.accountId(), index + 1,
                    nullable(line.description()), line.debit().setScale(2, RoundingMode.UNNECESSARY),
                    line.credit().setScale(2, RoundingMode.UNNECESSARY));
        }
        writeAudit(principal, "JOURNAL_DRAFT_CREATED", "JOURNAL", id, remoteIp);
        return journals(principal).stream().filter(journal -> journal.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public JournalRecord postJournal(AppPrincipal principal, String id, String remoteIp) {
        List<JournalPostCheck> rows = jdbcTemplate.query("""
                SELECT status, entry_date FROM journal_entries WHERE id = ? AND church_id = ? FOR UPDATE
                """, (result, row) -> new JournalPostCheck(
                result.getString("status"),
                result.getDate("entry_date").toLocalDate()), id, principal.churchId());
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Journal entry not found");
        if (!"DRAFT".equals(rows.getFirst().status())) throw new ResponseStatusException(CONFLICT, "Only draft journals can be posted");
        periodControlService.assertOpenPeriod(principal.churchId(), rows.getFirst().entryDate());
        List<JournalTotals> totals = jdbcTemplate.query("""
                SELECT COUNT(*) AS line_count, COALESCE(SUM(debit), 0) AS debit_total,
                       COALESCE(SUM(credit), 0) AS credit_total
                FROM journal_lines WHERE church_id = ? AND journal_sequence_id =
                    (SELECT sequence_id FROM journal_entries WHERE id = ? AND church_id = ?)
                """, (result, row) -> new JournalTotals(result.getLong("line_count"),
                result.getBigDecimal("debit_total"), result.getBigDecimal("credit_total")), principal.churchId(), id, principal.churchId());
        JournalTotals total = totals.getFirst();
        if (total.lineCount() < 2 || total.debit().compareTo(total.credit()) != 0 || total.debit().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A journal must have at least two lines and equal, non-zero debit and credit totals");
        }
        jdbcTemplate.update("""
                UPDATE journal_entries SET status = 'POSTED', posted_by_user_id = ?, posted_at = CURRENT_TIMESTAMP
                WHERE id = ? AND church_id = ? AND status = 'DRAFT'
                """, principal.id(), id, principal.churchId());
        writeAudit(principal, "JOURNAL_POSTED", "JOURNAL", id, remoteIp);
        return journals(principal).stream().filter(journal -> journal.id().equals(id)).findFirst().orElseThrow();
    }

    public List<LedgerLine> ledger(AppPrincipal principal, String accountId, LocalDate from, LocalDate to) {
        ensureAccount(principal.churchId(), accountId);
        StringBuilder sql = new StringBuilder("""
                SELECT j.id AS journal_id, j.entry_date, j.currency, j.reference, j.description AS journal_description,
                       l.description AS line_description, l.debit, l.credit, a.account_code, a.name AS account_name
                FROM journal_lines l
                JOIN journal_entries j ON j.church_id = l.church_id AND j.sequence_id = l.journal_sequence_id
                JOIN chart_accounts a ON a.church_id = l.church_id AND a.id = l.account_id
                WHERE l.church_id = ? AND l.account_id = ? AND j.status = 'POSTED'
                """);
        List<Object> parameters = new ArrayList<>(List.of(principal.churchId(), accountId));
        if (from != null) { sql.append(" AND j.entry_date >= ?"); parameters.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" AND j.entry_date <= ?"); parameters.add(Date.valueOf(to)); }
        sql.append(" ORDER BY j.entry_date, j.sequence_id, l.line_number LIMIT 500");
        return jdbcTemplate.query(sql.toString(), (result, row) -> new LedgerLine(
                result.getString("journal_id"), result.getDate("entry_date").toLocalDate(), result.getString("reference"),
                result.getString("journal_description"), result.getString("line_description"),
                result.getString("account_code"), result.getString("account_name"), result.getString("currency"),
                result.getBigDecimal("debit").toPlainString(), result.getBigDecimal("credit").toPlainString()), parameters.toArray());
    }

    public List<ExpenseRecord> expenses(AppPrincipal principal, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, category, vendor, description, incurred_on, amount, currency, status, decision_note,
                       payment_method, paid_on, created_at, version, ministry_id
                FROM expenses WHERE church_id = ?
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(principal.churchId());
        appendDateFilter(sql, parameters, "incurred_on", from, to);
        sql.append(" ORDER BY incurred_on DESC, sequence_id DESC LIMIT 500");
        return jdbcTemplate.query(sql.toString(), (result, row) -> new ExpenseRecord(
                result.getString("id"), result.getString("category"), result.getString("vendor"),
                result.getString("description"), result.getDate("incurred_on").toLocalDate(),
                result.getBigDecimal("amount").toPlainString(), result.getString("currency"), result.getString("status"),
                result.getString("decision_note"), result.getString("payment_method"),
                result.getDate("paid_on") == null ? null : result.getDate("paid_on").toLocalDate(),
                result.getTimestamp("created_at").toInstant(), result.getLong("version"),
                result.getString("ministry_id")), parameters.toArray());
    }

    @Transactional
    public ExpenseRecord createExpense(AppPrincipal principal, ExpenseRequest request, String remoteIp) {
        periodControlService.assertOpenPeriod(principal.churchId(), request.incurredOn());
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO expenses (id, church_id, category, vendor, description, incurred_on, amount, currency, ministry_id, requested_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), request.category().trim(), nullable(request.vendor()),
                request.description().trim(), Date.valueOf(request.incurredOn()), money(request.amount()),
                request.currency().trim().toUpperCase(Locale.ROOT), nullable(request.ministryId()), principal.id());
        writeAudit(principal, "EXPENSE_SUBMITTED", "EXPENSE", id, remoteIp);
        return expense(principal.churchId(), id);
    }

    @Transactional
    public ExpenseRecord decideExpense(AppPrincipal principal, String id, ExpenseDecision decision, String remoteIp) {
        if (!List.of("APPROVED", "REJECTED").contains(decision.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expense decision must be APPROVED or REJECTED");
        }
        int updated;
        if (decision.expectedVersion() != null) {
            updated = jdbcTemplate.update("""
                    UPDATE expenses SET status = ?, decided_by_user_id = ?, decision_note = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND status = 'PENDING' AND version = ?
                    """, decision.status(), principal.id(), nullable(decision.note()), id, principal.churchId(), decision.expectedVersion());
        } else {
            updated = jdbcTemplate.update("""
                    UPDATE expenses SET status = ?, decided_by_user_id = ?, decision_note = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND status = 'PENDING'
                    """, decision.status(), principal.id(), nullable(decision.note()), id, principal.churchId());
        }
        if (updated == 0) {
            ExpenseRecord current = expenseOrNull(principal.churchId(), id);
            if (current == null) throw new ResponseStatusException(NOT_FOUND, "Expense not found");
            if (decision.expectedVersion() != null && current.version() != decision.expectedVersion()) {
                throw new ResponseStatusException(CONFLICT, "This record was changed by another user. Reload before saving?");
            }
            throw new ResponseStatusException(CONFLICT, "Only pending expenses can be approved or rejected");
        }
        writeAudit(principal, "EXPENSE_" + decision.status(), "EXPENSE", id, remoteIp);
        return expense(principal.churchId(), id);
    }

    @Transactional
    public ExpenseRecord payExpense(AppPrincipal principal, String id, ExpensePayment payment, String remoteIp) {
        ExpenseRecord expense = expense(principal.churchId(), id);
        if (payment.paidOn().isBefore(expense.incurredOn())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment date cannot be before the expense date");
        }
        periodControlService.assertOpenPeriod(principal.churchId(), payment.paidOn());
        int updated;
        if (payment.expectedVersion() != null) {
            updated = jdbcTemplate.update("""
                    UPDATE expenses SET status = 'PAID', decided_by_user_id = ?, payment_method = ?, paid_on = ?,
                        version = version + 1, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND status = 'APPROVED' AND version = ?
                    """, principal.id(), payment.method().name(), Date.valueOf(payment.paidOn()),
                    id, principal.churchId(), payment.expectedVersion());
        } else {
            updated = jdbcTemplate.update("""
                    UPDATE expenses SET status = 'PAID', decided_by_user_id = ?, payment_method = ?, paid_on = ?,
                        version = version + 1, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND status = 'APPROVED'
                    """, principal.id(), payment.method().name(), Date.valueOf(payment.paidOn()), id, principal.churchId());
        }
        if (updated == 0) {
            ExpenseRecord current = expenseOrNull(principal.churchId(), id);
            if (current == null) throw new ResponseStatusException(NOT_FOUND, "Expense not found");
            if (payment.expectedVersion() != null && current.version() != payment.expectedVersion()) {
                throw new ResponseStatusException(CONFLICT, "This record was changed by another user. Reload before saving?");
            }
            throw new ResponseStatusException(CONFLICT, "Only approved expenses can be marked paid");
        }
        financePostingService.postPaidExpense(principal, expense.id(), expense.category(), expense.description(),
                expense.currency(), payment.paidOn(), new BigDecimal(expense.amount()), payment.method(), remoteIp);
        writeAudit(principal, "EXPENSE_PAID", "EXPENSE", id, remoteIp);
        return expense(principal.churchId(), id);
    }

    public List<BudgetRecord> budgets(AppPrincipal principal, int year) {
        return jdbcTemplate.query("""
                SELECT id, budget_year, item_type, category_or_fund, annual_amount, currency, notes, version, updated_at
                FROM budgets WHERE church_id = ? AND budget_year = ?
                ORDER BY item_type, category_or_fund
                """, (rs, row) -> new BudgetRecord(
                rs.getString("id"),
                rs.getInt("budget_year"),
                rs.getString("item_type"),
                rs.getString("category_or_fund"),
                rs.getBigDecimal("annual_amount").toPlainString(),
                rs.getString("currency"),
                rs.getString("notes"),
                rs.getLong("version"),
                rs.getTimestamp("updated_at").toInstant()
        ), principal.churchId(), year);
    }

    @Transactional
    public BudgetRecord upsertBudget(AppPrincipal principal, BudgetRequest request, String remoteIp) {
        if (!List.of("INCOME", "EXPENSE").contains(request.itemType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Budget item type must be INCOME or EXPENSE");
        }
        String categoryOrFund = request.categoryOrFund().trim();
        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        BigDecimal amount = money(request.annualAmount());
        if (amount.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Budget amount cannot be negative");
        }
        List<BudgetVersionRow> existing = jdbcTemplate.query("""
                SELECT id, version FROM budgets
                WHERE church_id = ? AND budget_year = ? AND item_type = ? AND category_or_fund = ?
                """, (rs, row) -> new BudgetVersionRow(rs.getString("id"), rs.getLong("version")),
                principal.churchId(), request.budgetYear(), request.itemType(), categoryOrFund);
        String id;
        if (existing.isEmpty()) {
            id = UUID.randomUUID().toString();
            jdbcTemplate.update("""
                    INSERT INTO budgets
                        (id, church_id, budget_year, item_type, category_or_fund, annual_amount, currency, notes,
                         created_by_user_id, updated_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.budgetYear(), request.itemType(), categoryOrFund,
                    amount, currency, nullable(request.notes()), principal.id(), principal.id());
        } else {
            id = existing.getFirst().id();
            if (request.expectedVersion() != null && existing.getFirst().version() != request.expectedVersion()) {
                throw new ResponseStatusException(CONFLICT, "This record was changed by another user. Reload before saving?");
            }
            int updated = jdbcTemplate.update("""
                    UPDATE budgets
                    SET annual_amount = ?, currency = ?, notes = ?, version = version + 1,
                        updated_by_user_id = ?, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND version = ?
                    """, amount, currency, nullable(request.notes()), principal.id(), id, principal.churchId(), existing.getFirst().version());
            if (updated == 0) {
                throw new ResponseStatusException(CONFLICT, "This record was changed by another user. Reload before saving?");
            }
        }
        writeAudit(principal, "BUDGET_SAVED", "BUDGET", id, remoteIp);
        return budgets(principal, request.budgetYear()).stream().filter(b -> b.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public void deleteBudget(AppPrincipal principal, String id, String remoteIp) {
        int deleted = jdbcTemplate.update("DELETE FROM budgets WHERE id = ? AND church_id = ?", id, principal.churchId());
        if (deleted == 0) throw new ResponseStatusException(NOT_FOUND, "Budget item not found");
        writeAudit(principal, "BUDGET_DELETED", "BUDGET", id, remoteIp);
    }

    public List<PeriodControlService.PeriodCloseRecord> periodCloses(AppPrincipal principal) {
        return periodControlService.listCloses(principal);
    }

    public PeriodControlService.PeriodCloseRecord closePeriod(
            AppPrincipal principal, PeriodControlService.ClosePeriodRequest request, String remoteIp) {
        return periodControlService.closePeriod(principal, request, remoteIp);
    }

    public PeriodControlService.PeriodCloseRecord reopenPeriod(AppPrincipal principal, String id, String remoteIp) {
        return periodControlService.reopenPeriod(principal, id, remoteIp);
    }

    public PendingApprovalsResponse pendingApprovals(
            AppPrincipal principal, boolean canApproveExpenses, boolean canPayExpenses, boolean canPostJournals) {
        List<ExpenseRecord> allExpenses = (canApproveExpenses || canPayExpenses) ? expenses(principal, null, null) : List.of();
        List<ExpenseRecord> pendingExpenses = canApproveExpenses
                ? allExpenses.stream().filter(e -> "PENDING".equals(e.status())).toList()
                : List.of();
        List<ExpenseRecord> approvedExpenses = canPayExpenses
                ? allExpenses.stream().filter(e -> "APPROVED".equals(e.status())).toList()
                : List.of();
        List<JournalRecord> draftJournals = canPostJournals
                ? journals(principal).stream().filter(j -> "DRAFT".equals(j.status())).toList()
                : List.of();
        return new PendingApprovalsResponse(pendingExpenses, approvedExpenses, draftJournals);
    }

    public List<AttendanceSession> attendanceSessions(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT s.id, s.title, s.held_on, s.notes, s.ministry_id, s.created_at,
                       COUNT(a.id) AS attendee_count,
                       SUM(CASE WHEN a.status = 'PRESENT' THEN 1 ELSE 0 END) AS present_count
                FROM attendance_sessions s LEFT JOIN attendance_entries a
                  ON a.church_id = s.church_id AND a.session_sequence_id = s.sequence_id AND a.archived_at IS NULL
                WHERE s.church_id = ? AND s.archived_at IS NULL
                GROUP BY s.sequence_id, s.id, s.title, s.held_on, s.notes, s.ministry_id, s.created_at
                ORDER BY s.held_on DESC, s.sequence_id DESC LIMIT 200
                """, (result, row) -> new AttendanceSession(result.getString("id"), result.getString("title"),
                result.getDate("held_on").toLocalDate(), result.getString("notes"), result.getLong("attendee_count"),
                result.getLong("present_count"), result.getTimestamp("created_at").toInstant(),
                result.getString("ministry_id")), principal.churchId());
    }

    @Transactional
    public AttendanceSession createAttendanceSession(AppPrincipal principal, AttendanceSessionRequest request, String remoteIp) {
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO attendance_sessions (id, church_id, title, held_on, notes, ministry_id, recorded_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), request.title().trim(), Date.valueOf(request.heldOn()),
                nullable(request.notes()), nullable(request.ministryId()), principal.id());
        writeAudit(principal, "ATTENDANCE_SESSION_CREATED", "ATTENDANCE_SESSION", id, remoteIp);
        return attendanceSessions(principal).stream().filter(session -> session.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public AttendanceSession recordAttendance(AppPrincipal principal, String sessionId, AttendanceEntryRequest request, String remoteIp) {
        Long sessionSequence = jdbcTemplate.query("""
                SELECT sequence_id FROM attendance_sessions WHERE id = ? AND church_id = ? AND archived_at IS NULL
                """, result -> result.next() ? result.getLong(1) : null, sessionId, principal.churchId());
        if (sessionSequence == null) throw new ResponseStatusException(NOT_FOUND, "Attendance session not found");
        ensurePerson(principal.churchId(), request.personId());
        jdbcTemplate.update("""
                INSERT INTO attendance_entries (id, church_id, session_sequence_id, person_id, status, recorded_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE archived_at = NULL, status = VALUES(status), recorded_by_user_id = VALUES(recorded_by_user_id), recorded_at = CURRENT_TIMESTAMP
                """, UUID.randomUUID().toString(), principal.churchId(), sessionSequence, request.personId(),
                request.status().name(), principal.id());
        writeAudit(principal, "ATTENDANCE_RECORDED", "ATTENDANCE_SESSION", sessionId, remoteIp);
        return attendanceSessions(principal).stream().filter(session -> session.id().equals(sessionId)).findFirst().orElseThrow();
    }

    @Transactional
    public AttendanceSession markAllPresent(AppPrincipal principal, String sessionId, String remoteIp) {
        List<AttendanceSessionMeta> metas = jdbcTemplate.query("""
                SELECT sequence_id, ministry_id FROM attendance_sessions WHERE id = ? AND church_id = ? AND archived_at IS NULL
                """, (rs, i) -> new AttendanceSessionMeta(rs.getLong("sequence_id"), rs.getString("ministry_id")),
                sessionId, principal.churchId());
        if (metas.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Attendance session not found");
        AttendanceSessionMeta meta = metas.getFirst();

        List<String> personIds;
        if (meta.ministryId() != null && !meta.ministryId().isBlank()) {
            personIds = jdbcTemplate.query("""
                    SELECT mm.person_id FROM ministry_members mm
                    JOIN people p ON p.church_id = mm.church_id AND p.id = mm.person_id
                    WHERE mm.church_id = ? AND mm.ministry_id = ? AND p.active = TRUE
                    """, (rs, i) -> rs.getString("person_id"), principal.churchId(), meta.ministryId());
        } else {
            personIds = jdbcTemplate.query("""
                    SELECT id FROM people WHERE church_id = ? AND active = TRUE LIMIT 1000
                    """, (rs, i) -> rs.getString("id"), principal.churchId());
        }
        for (String personId : personIds) {
            jdbcTemplate.update("""
                    INSERT INTO attendance_entries (id, church_id, session_sequence_id, person_id, status, recorded_by_user_id)
                    VALUES (?, ?, ?, ?, 'PRESENT', ?)
                    ON DUPLICATE KEY UPDATE archived_at = NULL, status = 'PRESENT', recorded_by_user_id = VALUES(recorded_by_user_id), recorded_at = CURRENT_TIMESTAMP
                    """, UUID.randomUUID().toString(), principal.churchId(), meta.sequenceId(), personId, principal.id());
        }
        writeAudit(principal, "ATTENDANCE_MARKED_ALL_PRESENT", "ATTENDANCE_SESSION", sessionId, remoteIp);
        return attendanceSessions(principal).stream().filter(session -> session.id().equals(sessionId)).findFirst().orElseThrow();
    }

    @Transactional
    public void deleteAttendanceSession(AppPrincipal principal, String sessionId, String remoteIp) {
        List<Long> sequences = jdbcTemplate.query(
                "SELECT sequence_id FROM attendance_sessions WHERE id = ? AND church_id = ? AND archived_at IS NULL",
                (rs, i) -> rs.getLong("sequence_id"),
                sessionId, principal.churchId());
        if (sequences.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Attendance session not found");
        long seq = sequences.getFirst();
        jdbcTemplate.update("UPDATE attendance_entries SET archived_at = CURRENT_TIMESTAMP WHERE church_id = ? AND session_sequence_id = ? AND archived_at IS NULL",
                principal.churchId(), seq);
        jdbcTemplate.update("UPDATE attendance_sessions SET archived_at = CURRENT_TIMESTAMP WHERE church_id = ? AND id = ? AND archived_at IS NULL",
                principal.churchId(), sessionId);
        writeAudit(principal, "ATTENDANCE_SESSION_DELETED", "ATTENDANCE_SESSION", sessionId, remoteIp);
    }

    @Transactional
    public AttendanceSession deleteAttendanceEntry(AppPrincipal principal, String sessionId, String personId, String remoteIp) {
        List<Long> sequences = jdbcTemplate.query(
                "SELECT sequence_id FROM attendance_sessions WHERE id = ? AND church_id = ? AND archived_at IS NULL",
                (rs, i) -> rs.getLong("sequence_id"),
                sessionId, principal.churchId());
        if (sequences.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Attendance session not found");
        int updated = jdbcTemplate.update(
                "UPDATE attendance_entries SET archived_at = CURRENT_TIMESTAMP WHERE church_id = ? AND session_sequence_id = ? AND person_id = ? AND archived_at IS NULL",
                principal.churchId(), sequences.getFirst(), personId);
        if (updated == 0) throw new ResponseStatusException(NOT_FOUND, "Attendance mark not found");
        writeAudit(principal, "ATTENDANCE_ENTRY_DELETED", "ATTENDANCE_SESSION", sessionId, remoteIp);
        return attendanceSessions(principal).stream().filter(session -> session.id().equals(sessionId)).findFirst().orElseThrow();
    }

    private record AttendanceSessionMeta(long sequenceId, String ministryId) { }

    public List<AttendancePerson> attendancePeople(AppPrincipal principal, String sessionId) {
        return jdbcTemplate.query("""
                SELECT a.person_id, CONCAT(p.first_name, ' ', p.last_name) AS person_name, a.status, a.recorded_at
                FROM attendance_entries a JOIN attendance_sessions s
                  ON s.church_id = a.church_id AND s.sequence_id = a.session_sequence_id
                JOIN people p ON p.church_id = a.church_id AND p.id = a.person_id
                WHERE s.church_id = ? AND s.id = ? AND s.archived_at IS NULL AND a.archived_at IS NULL ORDER BY person_name
                """, (result, row) -> new AttendancePerson(result.getString("person_id"),
                result.getString("person_name"), result.getString("status"), result.getTimestamp("recorded_at").toInstant()),
                principal.churchId(), sessionId);
    }

    public List<DirectoryPerson> attendanceDirectory(AppPrincipal principal) {
        return directoryPeople(principal.churchId());
    }

    public List<AssetRecord> assets(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT id, asset_tag, name, category, acquired_on, purchase_cost, currency, location,
                       condition_status, active, notes, created_at
                FROM church_assets WHERE church_id = ? ORDER BY asset_tag LIMIT 500
                """, (result, row) -> new AssetRecord(result.getString("id"), result.getString("asset_tag"),
                result.getString("name"), result.getString("category"),
                result.getDate("acquired_on") == null ? null : result.getDate("acquired_on").toLocalDate(),
                result.getBigDecimal("purchase_cost") == null ? null : result.getBigDecimal("purchase_cost").toPlainString(),
                result.getString("currency"), result.getString("location"), result.getString("condition_status"),
                result.getBoolean("active"), result.getString("notes"), result.getTimestamp("created_at").toInstant()), principal.churchId());
    }

    @Transactional
    public AssetRecord createAsset(AppPrincipal principal, AssetRequest request, String remoteIp) {
        String id = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO church_assets (id, church_id, asset_tag, name, category, acquired_on, purchase_cost,
                        currency, location, condition_status, notes, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.assetTag().trim(), request.name().trim(), request.category().trim(),
                    request.acquiredOn() == null ? null : Date.valueOf(request.acquiredOn()),
                    request.purchaseCost() == null ? null : money(request.purchaseCost()),
                    request.currency().trim().toUpperCase(Locale.ROOT), nullable(request.location()),
                    request.condition().name(), nullable(request.notes()), principal.id());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "That asset tag is already in use");
        }
        writeAudit(principal, "ASSET_REGISTERED", "ASSET", id, remoteIp);
        return assets(principal).stream().filter(asset -> asset.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public AssetRecord updateAsset(AppPrincipal principal, String id, AssetUpdateRequest request, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE church_assets SET condition_status = ?, location = ?, active = ?
                WHERE id = ? AND church_id = ?
                """, request.condition().name(), nullable(request.location()), request.active(), id, principal.churchId());
        if (updated == 0 && count("SELECT COUNT(*) FROM church_assets WHERE id = ? AND church_id = ?", id, principal.churchId()) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Asset not found");
        }
        writeAudit(principal, "ASSET_UPDATED", "ASSET", id, remoteIp);
        return assets(principal).stream().filter(asset -> asset.id().equals(id)).findFirst().orElseThrow();
    }

    public List<MinistryRecord> ministries(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT m.id, m.name, m.description, m.leader_person_id, m.ministry_type, m.parent_ministry_id,
                       CONCAT(p.first_name, ' ', p.last_name) AS leader_name,
                       p.profile_photo_public_id AS leader_photo_public_id, p.profile_photo_version AS leader_photo_version,
                       p.profile_photo_format AS leader_photo_format, m.active, m.created_at,
                       COUNT(mm.person_id) AS member_count
                FROM ministries m LEFT JOIN people p
                  ON p.church_id = m.church_id AND p.id = m.leader_person_id
                LEFT JOIN ministry_members mm ON mm.church_id = m.church_id AND mm.ministry_id = m.id
                WHERE m.church_id = ?
                GROUP BY m.id, m.name, m.description, m.leader_person_id, m.ministry_type, m.parent_ministry_id,
                         leader_photo_public_id, leader_photo_version, leader_photo_format,
                         leader_name, m.active, m.created_at
                ORDER BY m.ministry_type, m.name LIMIT 300
                """, (result, row) -> new MinistryRecord(result.getString("id"), result.getString("name"),
                result.getString("description"), result.getString("leader_person_id"), result.getString("leader_name"),
                MinistryType.valueOf(result.getString("ministry_type")), result.getString("parent_ministry_id"),
                result.getBoolean("active"), result.getLong("member_count"), result.getTimestamp("created_at").toInstant(),
                photoUrl(result, "leader_photo", hasAuthority(principal, "members.read"))), principal.churchId());
    }

    public List<DirectoryPerson> ministryDirectory(AppPrincipal principal) {
        return directoryPeople(principal.churchId());
    }

    @Transactional
    public MinistryRecord createMinistry(AppPrincipal principal, MinistryRequest request, String remoteIp) {
        MinistryType type = request.ministryType() == null ? MinistryType.MINISTRY : request.ministryType();
        if (request.leaderPersonId() != null && !request.leaderPersonId().isBlank()) ensurePerson(principal.churchId(), request.leaderPersonId());
        String parentId = validateMinistryParent(principal.churchId(), null, type, request.parentMinistryId());
        String id = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO ministries (id, church_id, name, description, leader_person_id, ministry_type,
                        parent_ministry_id, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.name().trim(), nullable(request.description()),
                    nullable(request.leaderPersonId()), type.name(), parentId, principal.id());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "A ministry with that name already exists");
        }
        writeAudit(principal, "MINISTRY_CREATED", "MINISTRY", id, remoteIp);
        return ministries(principal).stream().filter(ministry -> ministry.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public MinistryRecord updateMinistry(AppPrincipal principal, String id, MinistryUpdateRequest request, String remoteIp) {
        ensureMinistry(principal.churchId(), id);
        if (request.leaderPersonId() != null && !request.leaderPersonId().isBlank()) ensurePerson(principal.churchId(), request.leaderPersonId());
        String parentId = validateMinistryParent(principal.churchId(), id, request.ministryType(), request.parentMinistryId());
        if (request.ministryType() == MinistryType.DEPARTMENT
                && count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND parent_ministry_id = ? AND active = TRUE", principal.churchId(), id) > 0) {
            throw new ResponseStatusException(CONFLICT, "Move or archive this ministry's departments before changing it into a department");
        }
        if (!request.active() && count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND parent_ministry_id = ? AND active = TRUE", principal.churchId(), id) > 0) {
            throw new ResponseStatusException(CONFLICT, "Archive or move active departments before archiving their parent ministry");
        }
        try {
            jdbcTemplate.update("""
                    UPDATE ministries SET name = ?, description = ?, leader_person_id = ?, ministry_type = ?,
                        parent_ministry_id = ?, active = ?
                    WHERE id = ? AND church_id = ?
                    """, request.name().trim(), nullable(request.description()), nullable(request.leaderPersonId()),
                    request.ministryType().name(), parentId, request.active(), id, principal.churchId());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "A ministry or department with that name already exists");
        }
        writeAudit(principal, request.active() ? "MINISTRY_UPDATED" : "MINISTRY_ARCHIVED", "MINISTRY", id, remoteIp);
        return ministries(principal).stream().filter(ministry -> ministry.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public void archiveMinistry(AppPrincipal principal, String id, String remoteIp) {
        ensureMinistry(principal.churchId(), id);
        if (count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND parent_ministry_id = ? AND active = TRUE", principal.churchId(), id) > 0) {
            throw new ResponseStatusException(CONFLICT, "Archive or move active departments before archiving their parent ministry");
        }
        jdbcTemplate.update("UPDATE ministries SET active = FALSE WHERE id = ? AND church_id = ?", id, principal.churchId());
        writeAudit(principal, "MINISTRY_ARCHIVED", "MINISTRY", id, remoteIp);
    }

    private String validateMinistryParent(String churchId, String id, MinistryType type, String requestedParentId) {
        String parentId = nullable(requestedParentId);
        if (type == MinistryType.MINISTRY && parentId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A ministry cannot have a parent department");
        }
        if (parentId == null) return null;
        if (parentId.equals(id)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A department cannot be its own parent");
        List<String> parentTypes = jdbcTemplate.query("""
                SELECT ministry_type FROM ministries WHERE church_id = ? AND id = ? AND active = TRUE
                """, (result, row) -> result.getString("ministry_type"), churchId, parentId);
        if (parentTypes.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Parent ministry not found in this church");
        if (!MinistryType.MINISTRY.name().equals(parentTypes.getFirst())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Departments can only be nested directly under a ministry");
        }
        return parentId;
    }

    @Transactional
    public void addMinistryMember(AppPrincipal principal, String ministryId, MinistryMemberRequest request, String remoteIp) {
        ensureMinistry(principal.churchId(), ministryId);
        ministryStructureService.assertCanWriteUnit(principal, ministryId);
        ensurePerson(principal.churchId(), request.personId());
        try {
            jdbcTemplate.update("""
                    INSERT INTO ministry_members (church_id, ministry_id, person_id, role_name, joined_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, principal.churchId(), ministryId, request.personId(), request.role().trim(), Date.valueOf(request.joinedAt()));
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "This person is already a member of the ministry");
        }
        writeAudit(principal, "MINISTRY_MEMBER_ADDED", "MINISTRY", ministryId, remoteIp);
    }

    public List<MinistryMemberRecord> ministryMembers(AppPrincipal principal, String ministryId) {
        ensureMinistry(principal.churchId(), ministryId);
        return jdbcTemplate.query("""
                SELECT mm.person_id, CONCAT(p.first_name, ' ', p.last_name) AS person_name, mm.role_name, mm.joined_at,
                       p.profile_photo_public_id, p.profile_photo_version, p.profile_photo_format
                FROM ministry_members mm JOIN people p ON p.church_id = mm.church_id AND p.id = mm.person_id
                WHERE mm.church_id = ? AND mm.ministry_id = ? ORDER BY person_name
                """, (result, row) -> new MinistryMemberRecord(result.getString("person_id"), result.getString("person_name"),
                result.getString("role_name"), result.getDate("joined_at").toLocalDate(),
                photoUrl(result, "profile_photo", hasAuthority(principal, "members.read"))), principal.churchId(), ministryId);
    }

    @Transactional
    public void updateMinistryMember(AppPrincipal principal, String ministryId, String personId,
                                     MinistryMemberRequest request, String remoteIp) {
        ensureMinistry(principal.churchId(), ministryId);
        ministryStructureService.assertCanWriteUnit(principal, ministryId);
        ensurePerson(principal.churchId(), personId);
        int updated = jdbcTemplate.update("""
                UPDATE ministry_members SET role_name = ?, joined_at = ?
                WHERE church_id = ? AND ministry_id = ? AND person_id = ?
                """, request.role().trim(), Date.valueOf(request.joinedAt()), principal.churchId(), ministryId, personId);
        if (updated == 0) throw new ResponseStatusException(NOT_FOUND, "Ministry member not found");
        writeAudit(principal, "MINISTRY_MEMBER_UPDATED", "MINISTRY", ministryId, remoteIp);
    }

    @Transactional
    public void removeMinistryMember(AppPrincipal principal, String ministryId, String personId, String remoteIp) {
        ensureMinistry(principal.churchId(), ministryId);
        ministryStructureService.assertCanWriteUnit(principal, ministryId);
        int removed = jdbcTemplate.update("DELETE FROM ministry_members WHERE church_id = ? AND ministry_id = ? AND person_id = ?",
                principal.churchId(), ministryId, personId);
        if (removed == 0) throw new ResponseStatusException(NOT_FOUND, "Ministry member not found");
        jdbcTemplate.update("UPDATE ministries SET leader_person_id = NULL WHERE church_id = ? AND id = ? AND leader_person_id = ?",
                principal.churchId(), ministryId, personId);
        writeAudit(principal, "MINISTRY_MEMBER_REMOVED", "MINISTRY", ministryId, remoteIp);
    }

    public List<CmsPage> cmsPages(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT id, slug, title, body, status, page_type, navigation_label, excerpt, hero_title, hero_subtitle,
                       hero_image_url, seo_title, seo_description, featured, sort_order, sections, design,
                       created_at, updated_at, published_at
                FROM cms_pages WHERE church_id = ? ORDER BY updated_at DESC LIMIT 300
                """, (result, row) -> {
            try {
                String sectionsJson = result.getString("sections");
                String designJson = result.getString("design");
                return new CmsPage(result.getString("id"), result.getString("slug"), result.getString("title"),
                        result.getString("body"), result.getString("status"), CmsPageType.valueOf(result.getString("page_type")),
                        result.getString("navigation_label"), result.getString("excerpt"), result.getString("hero_title"),
                        result.getString("hero_subtitle"), result.getString("hero_image_url"), result.getString("seo_title"),
                        result.getString("seo_description"), result.getBoolean("featured"), result.getInt("sort_order"),
                        parseCmsSections(sectionsJson), parseCmsDesign(designJson),
                        result.getTimestamp("created_at").toInstant(), result.getTimestamp("updated_at").toInstant(),
                        result.getTimestamp("published_at") == null ? null : result.getTimestamp("published_at").toInstant());
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Stored CMS page content is invalid", exception);
            }
        }, principal.churchId());
    }

    static List<CmsSection> parseCmsSections(String sectionsJson) throws JsonProcessingException {
        if (sectionsJson == null || sectionsJson.isBlank()) return List.of();
        List<CmsSection> sections = CMS_JSON.readValue(sectionsJson, CMS_SECTIONS_TYPE);
        return sections == null ? List.of() : sections;
    }

    static CmsDesign parseCmsDesign(String designJson) throws JsonProcessingException {
        if (designJson == null || designJson.isBlank()) return CmsDesign.DEFAULT;
        CmsDesign design = CMS_JSON.readValue(designJson, CmsDesign.class);
        return design == null ? CmsDesign.DEFAULT : design;
    }

    @Transactional
    public CmsPage createCmsPage(AppPrincipal principal, CmsPageRequest request, String remoteIp) {
        CmsPageRequest normalized = normalizeCmsPage(request);
        String slug = normalized.slug();
        String id = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO cms_pages (id, church_id, slug, title, body, page_type, navigation_label, excerpt,
                        hero_title, hero_subtitle, hero_image_url, seo_title, seo_description, featured, sort_order,
                        sections, design, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), slug, normalized.title(), normalized.body(), normalized.pageType().name(),
                    normalized.navigationLabel(), normalized.excerpt(), normalized.heroTitle(), normalized.heroSubtitle(),
                    normalized.heroImageUrl(), normalized.seoTitle(), normalized.seoDescription(), normalized.featured(),
                    normalized.sortOrder(), json(normalized.sections()), json(normalized.design()), principal.id());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "A page with that slug already exists");
        }
        writeAudit(principal, "CMS_PAGE_CREATED", "CMS_PAGE", id, remoteIp);
        return cmsPages(principal).stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public CmsPage updateCmsPage(AppPrincipal principal, String id, CmsPageRequest request, String remoteIp) {
        CmsPageRequest normalized = normalizeCmsPage(request);
        String slug = normalized.slug();
        try {
            int updated = jdbcTemplate.update("""
                    UPDATE cms_pages SET slug = ?, title = ?, body = ?, page_type = ?, navigation_label = ?, excerpt = ?,
                        hero_title = ?, hero_subtitle = ?, hero_image_url = ?, seo_title = ?, seo_description = ?,
                        featured = ?, sort_order = ?, sections = ?, design = ?, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND church_id = ? AND status = 'DRAFT'
                    """, slug, normalized.title(), normalized.body(), normalized.pageType().name(), normalized.navigationLabel(),
                    normalized.excerpt(), normalized.heroTitle(), normalized.heroSubtitle(), normalized.heroImageUrl(),
                    normalized.seoTitle(), normalized.seoDescription(), normalized.featured(), normalized.sortOrder(),
                    json(normalized.sections()), json(normalized.design()), id, principal.churchId());
            if (updated == 0) {
                List<CmsPage> existing = cmsPages(principal).stream().filter(page -> page.id().equals(id)).toList();
                if (existing.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "CMS page not found");
                throw new ResponseStatusException(CONFLICT, "Published pages are immutable; create a new draft slug");
            }
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "A page with that slug already exists");
        }
        writeAudit(principal, "CMS_PAGE_UPDATED", "CMS_PAGE", id, remoteIp);
        return cmsPages(principal).stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public CmsPage publishCmsPage(AppPrincipal principal, String id, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE cms_pages SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND church_id = ? AND status = 'DRAFT'
                """, id, principal.churchId());
        if (updated == 0) {
            CmsPage page = cmsPages(principal).stream().filter(item -> item.id().equals(id)).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "CMS page not found"));
            throw new ResponseStatusException(CONFLICT, page.status().equals("PUBLISHED") ? "Page is already published" : "Page cannot be published");
        }
        writeAudit(principal, "CMS_PAGE_PUBLISHED", "CMS_PAGE", id, remoteIp);
        return cmsPages(principal).stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public void archiveCmsPage(AppPrincipal principal, String id, String remoteIp) {
        int updated = jdbcTemplate.update("""
                UPDATE cms_pages SET status = 'ARCHIVED', archived_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND church_id = ? AND status <> 'ARCHIVED'
                """, id, principal.churchId());
        if (updated == 0) {
            if (cmsPages(principal).stream().noneMatch(page -> page.id().equals(id))) throw new ResponseStatusException(NOT_FOUND, "CMS page not found");
            throw new ResponseStatusException(CONFLICT, "Page is already archived");
        }
        writeAudit(principal, "CMS_PAGE_ARCHIVED", "CMS_PAGE", id, remoteIp);
    }

    private CmsPageRequest normalizeCmsPage(CmsPageRequest request) {
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        if (!slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Slug must use lowercase letters, numbers, and hyphens");
        }
        CmsPageType pageType = request.pageType() == null ? CmsPageType.STANDARD : request.pageType();
        List<CmsSection> sections = request.sections() == null ? List.of() : new ArrayList<>(request.sections());
        if (sections.size() > 24) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A page can contain at most 24 content sections");
        for (CmsSection section : sections) {
            if (section == null || section.type() == null || section.heading() != null && section.heading().length() > 200
                    || section.body() != null && section.body().length() > 8000
                    || section.buttonText() != null && section.buttonText().length() > 80) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A page section has invalid or oversized content");
            }
            validateCmsUrl(section.imageUrl(), "Section image");
            validateCmsUrl(section.buttonUrl(), "Section button");
        }
        CmsDesign design = request.design() == null ? CmsDesign.DEFAULT : request.design();
        if (design.theme() == null || design.heroLayout() == null
                || !List.of("FOREST", "OCEAN", "SAND", "PLUM").contains(design.theme())
                || !List.of("SPLIT", "CENTERED", "MINIMAL").contains(design.heroLayout())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a supported CMS theme and hero layout");
        }
        validateCmsUrl(request.heroImageUrl(), "Hero image");
        String body = request.body() == null || request.body().isBlank()
                ? sections.stream().map(section -> String.join("\n", safe(section.heading()), safe(section.body()))).reduce("", (a, b) -> a + "\n" + b).trim()
                : request.body();
        if (body.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one content section or body text before saving");
        return new CmsPageRequest(slug, request.title().trim(), body, pageType, nullable(request.navigationLabel()),
                nullable(request.excerpt()), nullable(request.heroTitle()), nullable(request.heroSubtitle()), request.heroImageUrl(),
                nullable(request.seoTitle()), nullable(request.seoDescription()), request.featured(), Math.max(0, request.sortOrder()),
                sections, design);
    }

    private void validateCmsUrl(String value, String label) {
        if (value == null || value.isBlank()) return;
        String url = value.trim();
        if (url.length() > 1000 || !(url.startsWith("https://") || url.startsWith("/")) || url.startsWith("//") || url.contains("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " must be a secure https URL or a local site path");
        }
    }

    private String safe(String value) { return value == null ? "" : value; }

    private String json(Object value) {
        try { return CMS_JSON.writeValueAsString(value); }
        catch (JsonProcessingException exception) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CMS content could not be serialized"); }
    }

    public ReportSummary reportSummary(AppPrincipal principal, LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        List<Object> expenseParameters = new ArrayList<>();
        expenseParameters.add(principal.churchId());
        StringBuilder expenseSql = new StringBuilder("""
                SELECT currency, COUNT(*) AS count,
                       COALESCE(SUM(CASE WHEN status = 'PAID' THEN amount ELSE 0 END), 0) AS paid,
                       COALESCE(SUM(CASE WHEN status = 'PENDING' THEN amount ELSE 0 END), 0) AS pending
                FROM expenses WHERE church_id = ?
                """);
        appendDateFilter(expenseSql, expenseParameters, "incurred_on", from, to);
        expenseSql.append(" GROUP BY currency ORDER BY currency");
        List<ExpenseAmountSummary> expenseAmounts = jdbcTemplate.query(expenseSql.toString(),
                (result, row) -> new ExpenseAmountSummary(result.getString("currency"), result.getLong("count"),
                        result.getBigDecimal("paid").toPlainString(), result.getBigDecimal("pending").toPlainString()),
                expenseParameters.toArray());
        long expenseCount = expenseAmounts.stream().mapToLong(ExpenseAmountSummary::count).sum();
        List<Object> attendanceParameters = new ArrayList<>();
        attendanceParameters.add(principal.churchId());
        if (from != null) attendanceParameters.add(Date.valueOf(from));
        if (to != null) attendanceParameters.add(Date.valueOf(to));
        AttendanceSummary attendanceSummary = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT s.id) AS sessions, COUNT(a.id) AS marks,
                       SUM(CASE WHEN a.status = 'PRESENT' THEN 1 ELSE 0 END) AS present
                FROM attendance_sessions s LEFT JOIN attendance_entries a
                  ON a.church_id = s.church_id AND a.session_sequence_id = s.sequence_id AND a.archived_at IS NULL
                WHERE s.church_id = ? AND s.archived_at IS NULL
                """ + (from == null ? "" : " AND s.held_on >= ?") + (to == null ? "" : " AND s.held_on <= ?"),
                (result, row) -> new AttendanceSummary(result.getLong("sessions"), result.getLong("marks"), result.getLong("present")), attendanceParameters.toArray());
        List<Object> contributionParameters = new ArrayList<>();
        contributionParameters.add(principal.churchId());
        StringBuilder contributionSql = new StringBuilder("""
                SELECT currency, COUNT(*) AS count,
                       COALESCE(SUM(CASE WHEN entry_type = 'RECEIPT' THEN amount ELSE 0 END), 0) AS gross_received,
                       COALESCE(SUM(CASE WHEN entry_type = 'REVERSAL' THEN -amount ELSE 0 END), 0) AS reversed_amount,
                       COALESCE(SUM(amount), 0) AS net_amount
                FROM contributions WHERE church_id = ?
                """);
        appendDateFilter(contributionSql, contributionParameters, "received_on", from, to);
        contributionSql.append(" GROUP BY currency ORDER BY currency");
        List<ContributionTotal> contributionTotals = jdbcTemplate.query(contributionSql.toString(),
                (result, row) -> new ContributionTotal(result.getString("currency"), result.getLong("count"),
                        result.getBigDecimal("gross_received").toPlainString(), result.getBigDecimal("reversed_amount").toPlainString(),
                        result.getBigDecimal("net_amount").toPlainString()), contributionParameters.toArray());
        List<Object> ledgerParameters = new ArrayList<>();
        ledgerParameters.add(principal.churchId());
        StringBuilder ledgerSql = new StringBuilder("""
                SELECT a.category, j.currency, SUM(l.debit) AS debit_total, SUM(l.credit) AS credit_total
                FROM journal_lines l JOIN journal_entries j
                  ON j.church_id = l.church_id AND j.sequence_id = l.journal_sequence_id
                JOIN chart_accounts a ON a.church_id = l.church_id AND a.id = l.account_id
                WHERE l.church_id = ? AND j.status = 'POSTED'
                """);
        if (from != null) { ledgerSql.append(" AND j.entry_date >= ?"); ledgerParameters.add(Date.valueOf(from)); }
        if (to != null) { ledgerSql.append(" AND j.entry_date <= ?"); ledgerParameters.add(Date.valueOf(to)); }
        ledgerSql.append(" GROUP BY a.category, j.currency ORDER BY j.currency, a.category");
        List<LedgerTotal> ledgerTotals = jdbcTemplate.query(ledgerSql.toString(),
                (result, row) -> new LedgerTotal(result.getString("category"), result.getString("currency"),
                        result.getBigDecimal("debit_total").toPlainString(), result.getBigDecimal("credit_total").toPlainString()), ledgerParameters.toArray());
        long memberCount = count("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE", principal.churchId());
        long assetCount = count("SELECT COUNT(*) FROM church_assets WHERE church_id = ? AND active = TRUE", principal.churchId());
        long ministryCount = count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND active = TRUE", principal.churchId());
        long publishedPages = count("SELECT COUNT(*) FROM cms_pages WHERE church_id = ? AND status = 'PUBLISHED'", principal.churchId());
        return new ReportSummary(memberCount, expenseCount, expenseAmounts, attendanceSummary, assetCount, ministryCount,
                publishedPages, contributionTotals, ledgerTotals);
    }

    private ExpenseRecord expense(String churchId, String id) {
        ExpenseRecord record = expenseOrNull(churchId, id);
        if (record == null) throw new ResponseStatusException(NOT_FOUND, "Expense not found");
        return record;
    }

    private ExpenseRecord expenseOrNull(String churchId, String id) {
        List<ExpenseRecord> rows = jdbcTemplate.query("""
                SELECT id, category, vendor, description, incurred_on, amount, currency, status, decision_note,
                       payment_method, paid_on, created_at, version, ministry_id
                FROM expenses WHERE id = ? AND church_id = ?
                """, (result, row) -> new ExpenseRecord(result.getString("id"), result.getString("category"),
                result.getString("vendor"), result.getString("description"), result.getDate("incurred_on").toLocalDate(),
                result.getBigDecimal("amount").toPlainString(), result.getString("currency"), result.getString("status"),
                result.getString("decision_note"), result.getString("payment_method"),
                result.getDate("paid_on") == null ? null : result.getDate("paid_on").toLocalDate(),
                result.getTimestamp("created_at").toInstant(), result.getLong("version"),
                result.getString("ministry_id")), id, churchId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void ensureAccount(String churchId, String accountId) {
        if (count("SELECT COUNT(*) FROM chart_accounts WHERE church_id = ? AND id = ? AND active = TRUE", churchId, accountId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Active account not found");
        }
    }

    private void ensurePerson(String churchId, String personId) {
        if (count("SELECT COUNT(*) FROM people WHERE church_id = ? AND id = ? AND active = TRUE", churchId, personId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Active member/person not found in this church");
        }
    }

    private void ensureMinistry(String churchId, String ministryId) {
        if (count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND id = ?", churchId, ministryId) == 0
                && count("SELECT COUNT(*) FROM org_units WHERE church_id = ? AND id = ? AND active = TRUE", churchId, ministryId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Ministry not found");
        }
    }

    private List<DirectoryPerson> directoryPeople(String churchId) {
        return jdbcTemplate.query("""
                SELECT id, first_name, middle_name, last_name
                FROM people WHERE church_id = ? AND active = TRUE
                ORDER BY last_name, first_name LIMIT 1000
                """, (result, row) -> {
            String middleName = result.getString("middle_name");
            String name = result.getString("first_name") + (middleName == null || middleName.isBlank() ? " " : " " + middleName + " ")
                    + result.getString("last_name");
            return new DirectoryPerson(result.getString("id"), name);
        }, churchId);
    }

    private long count(String sql, Object... parameters) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, parameters);
        return count == null ? 0 : count;
    }

    private void appendDateFilter(StringBuilder sql, List<Object> parameters, String column, LocalDate from, LocalDate to) {
        if (from != null) { sql.append(" AND ").append(column).append(" >= ?"); parameters.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" AND ").append(column).append(" <= ?"); parameters.add(Date.valueOf(to)); }
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start date must not be after the end date");
        }
    }

    private BigDecimal money(BigDecimal amount) {
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amounts may have at most two decimal places");
        }
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String photoUrl(java.sql.ResultSet result, String prefix, boolean canReadMemberProfiles) throws java.sql.SQLException {
        if (!canReadMemberProfiles) return null;
        String publicId = result.getString(prefix + "_public_id");
        long version = result.getLong(prefix + "_version");
        if (result.wasNull() || publicId == null) return null;
        String format = result.getString(prefix + "_format");
        if (format == null) return null;
        return photoService.deliveryUrl(publicId, version, format);
    }

    private boolean hasAuthority(AppPrincipal principal, String authority) {
        return principal.authorities().stream().anyMatch(granted -> authority.equals(granted.getAuthority()));
    }

    private void writeAudit(AppPrincipal principal, String action, String entityType, String entityId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, ?, ?, ?)
                """, principal.churchId(), principal.id(), action, entityType, entityId, remoteIp);
    }

    private record JournalTotals(long lineCount, BigDecimal debit, BigDecimal credit) { }

    public enum AccountCategory { ASSET, LIABILITY, EQUITY, INCOME, EXPENSE }
    public enum AssetCondition { NEW, GOOD, NEEDS_REPAIR, RETIRED }
    public enum AttendanceStatus { PRESENT, ABSENT, EXCUSED }

    public record AccountRequest(String code, String name, AccountCategory category) { }
    public record AccountRecord(String id, String code, String name, String category, boolean active, Instant createdAt) { }
    public record JournalLineRequest(String accountId, String description, BigDecimal debit, BigDecimal credit) { }
    public record JournalRequest(LocalDate entryDate, String currency, String reference, String description, List<JournalLineRequest> lines) { }
    public record JournalRecord(String id, LocalDate entryDate, String currency, String reference, String description, String status,
                                String debitTotal, String creditTotal, long lineCount, Instant createdAt) { }
    public record LedgerLine(String journalId, LocalDate entryDate, String reference, String description,
                            String lineDescription, String accountCode, String accountName, String currency, String debit, String credit) { }
    public record ExpenseRequest(String category, String vendor, String description, LocalDate incurredOn,
                                 BigDecimal amount, String currency, String ministryId) {
        public ExpenseRequest(String category, String vendor, String description, LocalDate incurredOn,
                              BigDecimal amount, String currency) {
            this(category, vendor, description, incurredOn, amount, currency, null);
        }
    }
    public record ExpenseDecision(String status, String note, Long expectedVersion) {
        public ExpenseDecision(String status, String note) { this(status, note, null); }
    }
    public record ExpensePayment(LocalDate paidOn, ContributionMethod method, Long expectedVersion) {
        public ExpensePayment(LocalDate paidOn, ContributionMethod method) { this(paidOn, method, null); }
    }
    public record ExpenseRecord(String id, String category, String vendor, String description, LocalDate incurredOn,
                                String amount, String currency, String status, String decisionNote, String paymentMethod,
                                LocalDate paidOn, Instant createdAt, long version, String ministryId) {
        public ExpenseRecord(String id, String category, String vendor, String description, LocalDate incurredOn,
                             String amount, String currency, String status, String decisionNote, String paymentMethod,
                             LocalDate paidOn, Instant createdAt) {
            this(id, category, vendor, description, incurredOn, amount, currency, status, decisionNote, paymentMethod, paidOn, createdAt, 0L, null);
        }
        public ExpenseRecord(String id, String category, String vendor, String description, LocalDate incurredOn,
                             String amount, String currency, String status, String decisionNote, String paymentMethod,
                             LocalDate paidOn, Instant createdAt, long version) {
            this(id, category, vendor, description, incurredOn, amount, currency, status, decisionNote, paymentMethod, paidOn, createdAt, version, null);
        }
    }
    public record BudgetRequest(int budgetYear, String itemType, String categoryOrFund, BigDecimal annualAmount,
                                String currency, String notes, Long expectedVersion) { }
    public record BudgetRecord(String id, int budgetYear, String itemType, String categoryOrFund, String annualAmount,
                               String currency, String notes, long version, Instant updatedAt) { }
    public record PendingApprovalsResponse(List<ExpenseRecord> pendingExpenses,
                                           List<ExpenseRecord> approvedExpenses,
                                           List<JournalRecord> draftJournals) { }
    private record JournalPostCheck(String status, LocalDate entryDate) { }
    private record BudgetVersionRow(String id, long version) { }
    public record AttendanceSessionRequest(String title, LocalDate heldOn, String notes, String ministryId) {
        public AttendanceSessionRequest(String title, LocalDate heldOn, String notes) { this(title, heldOn, notes, null); }
    }
    public record AttendanceSession(String id, String title, LocalDate heldOn, String notes, long attendeeCount,
                                    long presentCount, Instant createdAt, String ministryId) {
        public AttendanceSession(String id, String title, LocalDate heldOn, String notes, long attendeeCount,
                                 long presentCount, Instant createdAt) {
            this(id, title, heldOn, notes, attendeeCount, presentCount, createdAt, null);
        }
    }
    public record AttendanceEntryRequest(String personId, AttendanceStatus status) { }
    public record AttendancePerson(String personId, String personName, String status, Instant recordedAt) { }
    public record DirectoryPerson(String id, String name) { }
    public record AssetRequest(String assetTag, String name, String category, LocalDate acquiredOn,
                               BigDecimal purchaseCost, String currency, String location, AssetCondition condition, String notes) { }
    public record AssetUpdateRequest(AssetCondition condition, String location, boolean active) { }
    public record AssetRecord(String id, String assetTag, String name, String category, LocalDate acquiredOn,
                              String purchaseCost, String currency, String location, String condition,
                              boolean active, String notes, Instant createdAt) { }
    public record MinistryRequest(String name, String description, String leaderPersonId, MinistryType ministryType,
                                  String parentMinistryId) { }
    public record MinistryUpdateRequest(String name, String description, String leaderPersonId, MinistryType ministryType,
                                        String parentMinistryId, boolean active) { }
    public record MinistryMemberRequest(String personId, String role, LocalDate joinedAt) { }
    public enum MinistryType { MINISTRY, DEPARTMENT }
    public record MinistryRecord(String id, String name, String description, String leaderPersonId, String leaderName,
                                 MinistryType ministryType, String parentMinistryId, boolean active, long memberCount,
                                 Instant createdAt, String leaderPhotoUrl) { }
    public record MinistryMemberRecord(String personId, String personName, String role, LocalDate joinedAt, String profilePhotoUrl) { }
    public enum CmsPageType { HOME, ABOUT, MINISTRIES, EVENTS, GIVING, CONTACT, NEWS, STANDARD }
    public enum CmsSectionType { TEXT, HIGHLIGHT, IMAGE, CALL_TO_ACTION, QUOTE }
    public record CmsSection(CmsSectionType type, String heading, String body, String imageUrl,
                             String buttonText, String buttonUrl) { }
    public record CmsDesign(String theme, String heroLayout) {
        public static final CmsDesign DEFAULT = new CmsDesign("FOREST", "SPLIT");
    }
    public record CmsPageRequest(String slug, String title, String body, CmsPageType pageType, String navigationLabel,
                                 String excerpt, String heroTitle, String heroSubtitle, String heroImageUrl,
                                 String seoTitle, String seoDescription, boolean featured, int sortOrder,
                                 List<CmsSection> sections, CmsDesign design) { }
    public record CmsPage(String id, String slug, String title, String body, String status, CmsPageType pageType,
                          String navigationLabel, String excerpt, String heroTitle, String heroSubtitle, String heroImageUrl,
                          String seoTitle, String seoDescription, boolean featured, int sortOrder,
                          List<CmsSection> sections, CmsDesign design, Instant createdAt,
                          Instant updatedAt, Instant publishedAt) { }
    public record ExpenseAmountSummary(String currency, long count, String paidAmount, String pendingAmount) { }
    public record ContributionTotal(String currency, long count, String grossReceived, String reversedAmount, String netAmount) { }
    public record LedgerTotal(String category, String currency, String debitTotal, String creditTotal) { }
    public record AttendanceSummary(long sessions, long marks, long present) { }
    public record ReportSummary(long activeMembers, long expenseCount, List<ExpenseAmountSummary> expenses,
                                AttendanceSummary attendance, long activeAssets, long activeMinistries,
                                long publishedPages, List<ContributionTotal> contributions, List<LedgerTotal> ledgerTotals) { }
}