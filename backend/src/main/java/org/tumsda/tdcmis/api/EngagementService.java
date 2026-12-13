package org.tumsda.tdcmis.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class EngagementService {
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);
    private final JdbcTemplate jdbcTemplate;

    public EngagementService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public DashboardResponse dashboard(AppPrincipal principal, DashboardRole requestedRole, Set<String> authorities) {
        List<DashboardRole> available = availableRoles(authorities);
        DashboardRole activeRole = (requestedRole != null && available.contains(requestedRole))
                ? requestedRole
                : available.getFirst();

        String currency = churchCurrency(principal.churchId());
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);
        String monthLabel = today.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH));

        List<DashboardCard> cards = switch (activeRole) {
            case TREASURER -> treasurerCards(principal.churchId(), currency, monthStart, today, monthLabel);
            case PASTOR -> pastorCards(principal.churchId(), monthStart, today, monthLabel);
            case CLERK -> clerkCards(principal.churchId(), monthStart, today, monthLabel);
            case LEADER -> leaderCards(principal, monthStart, today, monthLabel);
        };
        return new DashboardResponse(activeRole, available, currency, cards);
    }

    public List<NotificationItem> notifications(AppPrincipal principal, Set<String> authorities) {
        List<NotificationItem> items = new ArrayList<>();
        LocalDate today = LocalDate.now();

        if (authorities.contains("expenses.approve")) {
            long pendingCount = count("SELECT COUNT(*) FROM expenses WHERE church_id = ? AND status = 'PENDING'", principal.churchId());
            if (pendingCount > 0) {
                items.add(new NotificationItem(
                        "approvals-pending",
                        "APPROVAL",
                        "warning",
                        pendingCount + " expense claim" + (pendingCount == 1 ? "" : "s") + " awaiting approval",
                        "Review and approve or reject pending expense requests.",
                        "expenses",
                        null));
            }
        }
        if (authorities.contains("expenses.pay")) {
            long approvedCount = count("SELECT COUNT(*) FROM expenses WHERE church_id = ? AND status = 'APPROVED'", principal.churchId());
            if (approvedCount > 0) {
                items.add(new NotificationItem(
                        "approvals-payment",
                        "APPROVAL",
                        "info",
                        approvedCount + " approved expense" + (approvedCount == 1 ? "" : "s") + " awaiting payment",
                        "Record payment method and date to post to ledger.",
                        "expenses",
                        null));
            }
        }
        if (authorities.contains("finance.post")) {
            long drafts = count("SELECT COUNT(*) FROM journal_entries WHERE church_id = ? AND status = 'DRAFT'", principal.churchId());
            if (drafts > 0) {
                items.add(new NotificationItem(
                        "approvals-journals",
                        "APPROVAL",
                        "info",
                        drafts + " draft journal" + (drafts == 1 ? "" : "s") + " ready to post",
                        "Review balanced drafts in Accounts & Ledger.",
                        "finance",
                        null));
            }
        }

        if (authorities.contains("ministries.read")) {
            List<ExpiringTerm> expiring = jdbcTemplate.query("""
                    SELECT a.id, u.name AS unit_name, p.title AS position_title,
                           CONCAT(pe.first_name, ' ', pe.last_name) AS person_name, a.term_end
                    FROM org_assignments a
                    JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                    JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                    JOIN people pe ON pe.church_id = a.church_id AND pe.id = a.person_id
                    WHERE a.church_id = ? AND a.status = 'ACTIVE' AND u.active = TRUE
                      AND a.term_end IS NOT NULL AND a.term_end <= ?
                    ORDER BY a.term_end ASC LIMIT 10
                    """, (rs, i) -> new ExpiringTerm(
                    rs.getString("id"), rs.getString("unit_name"), rs.getString("position_title"),
                    rs.getString("person_name"), rs.getDate("term_end").toLocalDate()
            ), principal.churchId(), Date.valueOf(today.plusDays(60)));
            for (ExpiringTerm t : expiring) {
                long days = ChronoUnit.DAYS.between(today, t.termEnd());
                String severity = days <= 14 ? "danger" : "warning";
                String timing = days < 0 ? "Expired " + Math.abs(days) + "d ago" : days == 0 ? "Ends today" : "Ends in " + days + "d";
                items.add(new NotificationItem(
                        "term-" + t.id(),
                        "TERM_EXPIRY",
                        severity,
                        t.personName() + " · " + t.positionTitle() + " (" + timing + ")",
                        t.unitName() + " · Prepare nominating or handover.",
                        "ministries",
                        t.termEnd().toString()));
            }
        }

        if (authorities.contains("members.read")) {
            List<BirthdayPerson> people = jdbcTemplate.query("""
                    SELECT id, first_name, last_name, birth_date
                    FROM people
                    WHERE church_id = ? AND active = TRUE AND birth_date IS NOT NULL
                    """, (rs, i) -> new BirthdayPerson(
                    rs.getString("id"),
                    rs.getString("first_name") + " " + rs.getString("last_name"),
                    rs.getDate("birth_date").toLocalDate()
            ), principal.churchId());
            for (BirthdayPerson bp : people) {
                MonthDay md = MonthDay.from(bp.birthDate());
                LocalDate upcoming;
                try {
                    upcoming = md.atYear(today.getYear());
                } catch (Exception ignored) {
                    upcoming = LocalDate.of(today.getYear(), 2, 28);
                }
                if (upcoming.isBefore(today)) {
                    upcoming = upcoming.plusYears(1);
                }
                long days = ChronoUnit.DAYS.between(today, upcoming);
                if (days >= 0 && days <= 14) {
                    items.add(new NotificationItem(
                            "bday-" + bp.id(),
                            "BIRTHDAY",
                            "info",
                            bp.name() + "'s birthday " + (days == 0 ? "is today!" : "on " + SHORT_DATE.format(upcoming)),
                            "Send a warm greeting from the church family.",
                            "membership",
                            upcoming.toString()));
                }
            }
        }

        if (authorities.contains("attendance.read")) {
            List<LocalDate> latest = jdbcTemplate.query("""
                    SELECT MAX(held_on) AS last_held FROM attendance_sessions WHERE church_id = ?
                    """, (rs, i) -> rs.getDate("last_held") == null ? null : rs.getDate("last_held").toLocalDate(),
                    principal.churchId());
            LocalDate lastHeld = latest.isEmpty() ? null : latest.getFirst();
            if (lastHeld == null || lastHeld.isBefore(today.minusDays(10))) {
                items.add(new NotificationItem(
                        "attendance-missing",
                        "ATTENDANCE",
                        "warning",
                        lastHeld == null ? "No attendance registers recorded yet" : "No attendance recorded since " + SHORT_DATE.format(lastHeld),
                        "Open Attendance to start a Sabbath or ministry register.",
                        "attendance",
                        lastHeld == null ? null : lastHeld.toString()));
            }
        }

        return items;
    }

    private List<DashboardCard> treasurerCards(String churchId, String currency, LocalDate monthStart, LocalDate today, String monthLabel) {
        long receiptCount = count("SELECT COUNT(*) FROM contributions WHERE church_id = ? AND received_on BETWEEN ? AND ? AND entry_type = 'RECEIPT'",
                churchId, Date.valueOf(monthStart), Date.valueOf(today));
        BigDecimal netGiving = sumDecimal("SELECT COALESCE(SUM(amount), 0) FROM contributions WHERE church_id = ? AND received_on BETWEEN ? AND ?",
                churchId, Date.valueOf(monthStart), Date.valueOf(today));
        long pendingExp = count("SELECT COUNT(*) FROM expenses WHERE church_id = ? AND status IN ('PENDING', 'APPROVED')", churchId);
        BigDecimal pendingAmt = sumDecimal("SELECT COALESCE(SUM(amount), 0) FROM expenses WHERE church_id = ? AND status IN ('PENDING', 'APPROVED')", churchId);
        long unmatchedMpesa = count("SELECT COUNT(*) FROM mpesa_statement_lines WHERE church_id = ? AND match_status = 'UNMATCHED'", churchId);
        long draftJournals = count("SELECT COUNT(*) FROM journal_entries WHERE church_id = ? AND status = 'DRAFT'", churchId);

        return List.of(
                new DashboardCard("giving-month", "Net giving", receiptCount == 0 ? null : formatMoney(netGiving, currency),
                        "Net tithes & offerings", monthLabel, "No contributions recorded this month", "giving"),
                new DashboardCard("expenses-queue", "Open expenses", pendingExp == 0 ? null : formatMoney(pendingAmt, currency),
                        pendingExp + " claim(s) pending or unpaid", "Current queue", "No pending or unpaid expense claims", "expenses"),
                new DashboardCard("mpesa-unmatched", "M-Pesa reconciliation", unmatchedMpesa == 0 ? null : String.valueOf(unmatchedMpesa),
                        "Unmatched statement inflows", "Imported statements", "All imported M-Pesa lines matched", "giving"),
                new DashboardCard("draft-journals", "Draft journals", draftJournals == 0 ? null : String.valueOf(draftJournals),
                        "Awaiting ledger posting", "Accounts & Ledger", "No unposted journal drafts", "finance")
        );
    }

    private List<DashboardCard> pastorCards(String churchId, LocalDate monthStart, LocalDate today, String monthLabel) {
        long activeMembers = count("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE", churchId);
        long baptized = count("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE AND baptism_status = 'BAPTIZED'", churchId);
        long upcomingEvents = count("SELECT COUNT(*) FROM church_events WHERE church_id = ? AND status = 'SCHEDULED' AND starts_at >= ?",
                churchId, java.sql.Timestamp.valueOf(today.atStartOfDay()));
        long presentMarks = count("""
                SELECT COALESCE(SUM(CASE WHEN a.status = 'PRESENT' THEN 1 ELSE 0 END), 0)
                FROM attendance_entries a
                JOIN attendance_sessions s ON s.church_id = a.church_id AND s.sequence_id = a.session_sequence_id
                WHERE a.church_id = ? AND s.held_on BETWEEN ? AND ?
                """, churchId, Date.valueOf(monthStart), Date.valueOf(today));
        long expiringTerms = count("""
                SELECT COUNT(*) FROM org_assignments
                WHERE church_id = ? AND status = 'ACTIVE' AND term_end IS NOT NULL AND term_end <= ?
                """, churchId, Date.valueOf(today.plusDays(60)));

        return List.of(
                new DashboardCard("shepherd-members", "Church directory", activeMembers == 0 ? null : String.format(Locale.ENGLISH, "%,d", activeMembers),
                        baptized + " baptized members", "Active roster", "No members registered yet", "membership"),
                new DashboardCard("shepherd-events", "Upcoming services & events", upcomingEvents == 0 ? null : String.valueOf(upcomingEvents),
                        "Scheduled on church calendar", "From " + SHORT_DATE.format(today), "No upcoming scheduled events", "events"),
                new DashboardCard("shepherd-attendance", "Attendance check-ins", presentMarks == 0 ? null : String.valueOf(presentMarks),
                        "Members marked present", monthLabel, "No attendance recorded this month", "attendance"),
                new DashboardCard("shepherd-terms", "Leadership terms ending", expiringTerms == 0 ? null : String.valueOf(expiringTerms),
                        "Terms ending within 60 days", "Next 60 days", "No terms expiring soon", "ministries")
        );
    }

    private List<DashboardCard> clerkCards(String churchId, LocalDate monthStart, LocalDate today, String monthLabel) {
        long activeMembers = count("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE", churchId);
        long unconfirmed = count("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE AND baptism_status = 'UNCONFIRMED'", churchId);
        long sessionsMonth = count("SELECT COUNT(*) FROM attendance_sessions WHERE church_id = ? AND held_on BETWEEN ? AND ?",
                churchId, Date.valueOf(monthStart), Date.valueOf(today));
        long vacantPositions = count("""
                SELECT COUNT(*) FROM org_positions p
                JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                WHERE p.church_id = ? AND p.active = TRUE AND u.active = TRUE
                  AND NOT EXISTS (
                      SELECT 1 FROM org_assignments a
                      WHERE a.church_id = p.church_id AND a.position_id = p.id AND a.status = 'ACTIVE'
                  )
                """, churchId);
        long recentAudit = count("SELECT COUNT(*) FROM audit_logs WHERE church_id = ? AND created_at >= ?",
                churchId, java.sql.Timestamp.valueOf(today.minusDays(7).atStartOfDay()));

        return List.of(
                new DashboardCard("clerk-members", "Member records", activeMembers == 0 ? null : String.valueOf(activeMembers),
                        unconfirmed + " unconfirmed baptism", "Active directory", "No members registered yet", "membership"),
                new DashboardCard("clerk-attendance", "Attendance registers", sessionsMonth == 0 ? null : String.valueOf(sessionsMonth),
                        "Sessions logged", monthLabel, "No registers created this month", "attendance"),
                new DashboardCard("clerk-vacancies", "Vacant board/ministry roles", vacantPositions == 0 ? null : String.valueOf(vacantPositions),
                        "Open positions to fill", "Current structure", "All defined positions filled", "ministries"),
                new DashboardCard("clerk-audit", "Audit entries", recentAudit == 0 ? null : String.valueOf(recentAudit),
                        "Logged system actions", "Last 7 days", "No activity logged in 7 days", "audit")
        );
    }

    private List<DashboardCard> leaderCards(AppPrincipal principal, LocalDate monthStart, LocalDate today, String monthLabel) {
        long activeUnits = count("SELECT COUNT(*) FROM org_units WHERE church_id = ? AND active = TRUE", principal.churchId());
        long rosterMembers = count("SELECT COUNT(*) FROM ministry_members WHERE church_id = ?", principal.churchId());
        long ministryEvents = count("SELECT COUNT(*) FROM church_events WHERE church_id = ? AND ministry_id IS NOT NULL AND status = 'SCHEDULED' AND starts_at >= ?",
                principal.churchId(), java.sql.Timestamp.valueOf(today.atStartOfDay()));
        long ministrySessions = count("SELECT COUNT(*) FROM attendance_sessions WHERE church_id = ? AND held_on BETWEEN ? AND ?",
                principal.churchId(), Date.valueOf(monthStart), Date.valueOf(today));

        return List.of(
                new DashboardCard("leader-units", "Active ministries & teams", activeUnits == 0 ? null : String.valueOf(activeUnits),
                        rosterMembers + " roster placements", "Church structure", "No ministries configured yet", "ministries"),
                new DashboardCard("leader-events", "Ministry events", ministryEvents == 0 ? null : String.valueOf(ministryEvents),
                        "Upcoming scheduled activities", "From " + SHORT_DATE.format(today), "No ministry-linked events scheduled", "events"),
                new DashboardCard("leader-attendance", "Attendance sessions", ministrySessions == 0 ? null : String.valueOf(ministrySessions),
                        "Recorded gatherings", monthLabel, "No gatherings recorded this month", "attendance")
        );
    }

    private List<DashboardRole> availableRoles(Set<String> authorities) {
        List<DashboardRole> list = new ArrayList<>();
        if (authorities.contains("finance.read") || authorities.contains("giving.read")) list.add(DashboardRole.TREASURER);
        if (authorities.contains("reports.read") || authorities.contains("events.read")) list.add(DashboardRole.PASTOR);
        if (authorities.contains("members.write") || authorities.contains("audit.read")) list.add(DashboardRole.CLERK);
        if (authorities.contains("ministries.read")) list.add(DashboardRole.LEADER);
        if (list.isEmpty()) list.add(DashboardRole.CLERK);
        return list;
    }

    private String churchCurrency(String churchId) {
        List<String> list = jdbcTemplate.query("SELECT default_currency FROM churches WHERE id = ?",
                (rs, i) -> rs.getString("default_currency"), churchId);
        return list.isEmpty() ? "KES" : list.getFirst();
    }

    private Long count(String sql, Object... args) {
        Long val = jdbcTemplate.queryForObject(sql, Long.class, args);
        return val == null ? 0L : val;
    }

    private BigDecimal sumDecimal(String sql, Object... args) {
        BigDecimal val = jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
        return val == null ? BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY) : val.setScale(2, RoundingMode.HALF_UP);
    }

    private String formatMoney(BigDecimal val, String currency) {
        DecimalFormat fmt = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return currency + " " + fmt.format(val);
    }

    public enum DashboardRole { TREASURER, PASTOR, CLERK, LEADER }

    public record DashboardCard(
            String key,
            String title,
            String value,
            String metric,
            String period,
            String emptyState,
            String targetModule) { }

    public record DashboardResponse(
            DashboardRole activeRole,
            List<DashboardRole> availableRoles,
            String currency,
            List<DashboardCard> cards) { }

    public record NotificationItem(
            String id,
            String kind,
            String severity,
            String title,
            String detail,
            String targetModule,
            String date) { }

    private record ExpiringTerm(String id, String unitName, String positionTitle, String personName, LocalDate termEnd) { }
    private record BirthdayPerson(String id, String name, LocalDate birthDate) { }
}
