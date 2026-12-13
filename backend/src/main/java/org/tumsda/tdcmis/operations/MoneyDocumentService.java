package org.tumsda.tdcmis.operations;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionService;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MoneyDocumentService {
    private static final Color PRIMARY = new Color(0x17, 0x3B, 0x57);
    private static final Color SECONDARY = new Color(0x25, 0x6B, 0x73);
    private static final Color MUTED = new Color(0x5B, 0x6A, 0x79);
    private static final Color ROW_ALT = new Color(0xF5, 0xF8, 0xFA);
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private final JdbcTemplate jdbcTemplate;
    private final ContributionService contributionService;

    public MoneyDocumentService(JdbcTemplate jdbcTemplate, ContributionService contributionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.contributionService = contributionService;
    }

    public byte[] receiptPdf(AppPrincipal principal, String contributionId) {
        ContributionService.ContributionRecord record = contributionService.getById(principal, contributionId);
        ChurchMeta church = churchMeta(principal.churchId());

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A5.rotate(), 32, 32, 28, 28);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, PRIMARY);
            Font subtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 9, MUTED);
            Font badgeFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, SECONDARY);
            Font labelFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, MUTED);
            Font valFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);
            Font amountFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, PRIMARY);

            doc.add(new Paragraph(church.name(), titleFont));
            String contact = String.join(" · ", List.of(safe(church.phone()), safe(church.email()), safe(church.address()))
                    .stream().filter(s -> !s.isBlank()).toList());
            if (!contact.isBlank()) {
                doc.add(new Paragraph(contact, subtitleFont));
            }
            Paragraph docKind = new Paragraph(
                    "REVERSAL".equals(record.entryType()) ? "OFFICIAL CONTRIBUTION REVERSAL" : "OFFICIAL CONTRIBUTION RECEIPT",
                    badgeFont);
            docKind.setSpacingBefore(8);
            docKind.setSpacingAfter(10);
            doc.add(docKind);

            PdfPTable table = new PdfPTable(2);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{1.2f, 2.4f});

            addReceiptRow(table, "Receipt number", record.id().substring(0, 8).toUpperCase(Locale.ROOT), labelFont, valFont);
            addReceiptRow(table, "Date received", DISPLAY_DATE.format(record.receivedOn()), labelFont, valFont);
            addReceiptRow(table, "Member / Donor", record.donorName() != null ? record.donorName() : "Unspecified giver", labelFont, valFont);
            addReceiptRow(table, "Giving fund", record.fund(), labelFont, valFont);
            addReceiptRow(table, "Payment method", humanize(record.method()), labelFont, valFont);
            addReceiptRow(table, "Reference", record.reference() != null ? record.reference() : "—", labelFont, valFont);
            addReceiptRow(table, "Amount", formatMoney(record.amount(), record.currency()), labelFont, amountFont);
            addReceiptRow(table, "Status", record.reversed() ? "Reversed" : humanize(record.entryType()), labelFont, valFont);
            if (record.notes() != null && !record.notes().isBlank()) {
                addReceiptRow(table, "Notes", record.notes(), labelFont, valFont);
            }
            if (record.reversalReason() != null && !record.reversalReason().isBlank()) {
                addReceiptRow(table, "Reversal reason", record.reversalReason(), labelFont, valFont);
            }
            doc.add(table);

            Paragraph footer = new Paragraph(
                    "Generated on " + DISPLAY_DATE.format(LocalDate.now()) + " · Authorised church stewardship record",
                    subtitleFont);
            footer.setSpacingBefore(14);
            doc.add(footer);
            doc.close();
            return out.toByteArray();
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate receipt PDF");
        }
    }

    public byte[] annualStatementPdf(AppPrincipal principal, int year, String memberId, String donorName) {
        ContributionService.AnnualStatementResponse statement =
                contributionService.memberStatement(principal, year, memberId, donorName);
        ChurchMeta church = churchMeta(principal.churchId());

        List<ReportSection> sections = new ArrayList<>();
        sections.add(new ReportSection(
                "Annual Summary (" + statement.year() + ")",
                List.of("Member / Donor", "Membership No.", "Gross Received", "Reversed", "Net Total"),
                List.of(List.of(
                        statement.donorName(),
                        statement.membershipNumber() != null ? statement.membershipNumber() : "—",
                        formatMoney(statement.grossReceived(), statement.currency()),
                        formatMoney(statement.reversedAmount(), statement.currency()),
                        formatMoney(statement.netAmount(), statement.currency())
                )),
                List.of(false, false, true, true, true)
        ));

        sections.add(new ReportSection(
                "Giving by Fund",
                List.of("Fund", "Entries", "Gross Received", "Reversed", "Net Total"),
                statement.fundTotals().stream().map(f -> List.of(
                        f.fund(),
                        String.valueOf(f.count()),
                        formatMoney(f.grossReceived(), statement.currency()),
                        formatMoney(f.reversedAmount(), statement.currency()),
                        formatMoney(f.netAmount(), statement.currency())
                )).toList(),
                List.of(false, true, true, true, true)
        ));

        sections.add(new ReportSection(
                "Itemized Receipts",
                List.of("Date", "Fund", "Method", "Reference", "Type", "Amount"),
                statement.records().stream().map(r -> List.of(
                        DISPLAY_DATE.format(r.receivedOn()),
                        r.fund(),
                        humanize(r.method()),
                        r.reference() != null ? r.reference() : "—",
                        r.reversed() ? "Reversed" : humanize(r.entryType()),
                        formatMoney(r.amount(), r.currency())
                )).toList(),
                List.of(false, false, false, false, false, true)
        ));

        ReportDocument report = new ReportDocument(
                ReportTemplate.GIVING_SUMMARY,
                "Annual Member Giving Statement · " + statement.year(),
                statement.donorName() + (statement.membershipNumber() != null ? " (" + statement.membershipNumber() + ")" : ""),
                church.name(),
                statement.currency(),
                LocalDate.of(year, 1, 1),
                LocalDate.of(year, 12, 31),
                Instant.now(),
                sections
        );
        return renderReportPdf(report);
    }

    public ReportDocument buildReport(AppPrincipal principal, ReportTemplate template, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date cannot be after end date");
        }
        ChurchMeta church = churchMeta(principal.churchId());
        String currency = church.currency();
        String periodText = (from == null ? "Beginning" : DISPLAY_DATE.format(from))
                + " to " + (to == null ? DISPLAY_DATE.format(LocalDate.now()) : DISPLAY_DATE.format(to));

        List<ReportSection> sections = switch (template) {
            case GIVING_SUMMARY -> List.of(
                    givingByFundSection(principal.churchId(), from, to, currency),
                    givingByMethodSection(principal.churchId(), from, to, currency));
            case EXPENSES_BY_CATEGORY -> List.of(
                    expensesByCategorySection(principal.churchId(), from, to, currency));
            case INCOME_AND_EXPENDITURE -> List.of(
                    incomeAndExpenditureSection(principal.churchId(), from, to, currency),
                    givingByFundSection(principal.churchId(), from, to, currency),
                    expensesByCategorySection(principal.churchId(), from, to, currency));
            case FUND_BALANCES -> List.of(
                    fundBalancesSection(principal.churchId(), from, to, currency));
            case BUDGET_VS_ACTUAL -> List.of(
                    budgetVsActualSection(principal.churchId(), from, to, currency));
            case MONTHLY_BOARD_PACK -> List.of(
                    incomeAndExpenditureSection(principal.churchId(), from, to, currency),
                    givingByFundSection(principal.churchId(), from, to, currency),
                    expensesByCategorySection(principal.churchId(), from, to, currency),
                    fundBalancesSection(principal.churchId(), from, to, currency),
                    attendanceTrendSection(principal.churchId(), from, to),
                    membershipSection(principal.churchId(), from, to));
            case ATTENDANCE_TREND -> List.of(
                    attendanceTrendSection(principal.churchId(), from, to));
            case MEMBERSHIP -> List.of(
                    membershipSection(principal.churchId(), from, to));
        };

        return new ReportDocument(
                template,
                template.title(),
                "Period: " + periodText,
                church.name(),
                currency,
                from,
                to,
                Instant.now(),
                sections
        );
    }

    public byte[] reportPdf(AppPrincipal principal, ReportTemplate template, LocalDate from, LocalDate to) {
        return renderReportPdf(buildReport(principal, template, from, to));
    }

    public byte[] reportExcel(AppPrincipal principal, ReportTemplate template, LocalDate from, LocalDate to) {
        ReportDocument doc = buildReport(principal, template, from, to);
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle titleStyle = workbook.createCellStyle();
            XSSFFont titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 13);
            titleStyle.setFont(titleFont);

            CellStyle headerStyle = workbook.createCellStyle();
            XSSFFont headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            if (doc.sections().size() > 1 && template == ReportTemplate.MONTHLY_BOARD_PACK) {
                for (ReportSection section : doc.sections()) {
                    String safeSheet = section.heading().replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
                    if (safeSheet.length() > 30) safeSheet = safeSheet.substring(0, 30);
                    Sheet sheet = workbook.createSheet(safeSheet);
                    writeExcelHeader(sheet, doc, titleStyle);
                    writeExcelSection(sheet, 3, section, headerStyle);
                }
            } else {
                Sheet sheet = workbook.createSheet(template.title().length() > 30 ? template.title().substring(0, 30) : template.title());
                writeExcelHeader(sheet, doc, titleStyle);
                int rowIndex = 3;
                for (ReportSection section : doc.sections()) {
                    rowIndex = writeExcelSection(sheet, rowIndex, section, headerStyle) + 2;
                }
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate Excel report");
        }
    }

    private void writeExcelHeader(Sheet sheet, ReportDocument doc, CellStyle titleStyle) {
        Row r0 = sheet.createRow(0);
        Cell c0 = r0.createCell(0);
        c0.setCellValue(doc.churchName() + " — " + doc.title());
        c0.setCellStyle(titleStyle);
        Row r1 = sheet.createRow(1);
        r1.createCell(0).setCellValue(doc.subtitle() + " · Currency: " + doc.defaultCurrency());
    }

    private int writeExcelSection(Sheet sheet, int startRow, ReportSection section, CellStyle headerStyle) {
        Row titleRow = sheet.createRow(startRow);
        titleRow.createCell(0).setCellValue(section.heading());
        Row headRow = sheet.createRow(startRow + 1);
        for (int c = 0; c < section.columns().size(); c++) {
            Cell cell = headRow.createCell(c);
            cell.setCellValue(section.columns().get(c));
            cell.setCellStyle(headerStyle);
        }
        int currentRow = startRow + 2;
        for (List<String> rowValues : section.rows()) {
            Row row = sheet.createRow(currentRow++);
            for (int c = 0; c < rowValues.size(); c++) {
                row.createCell(c).setCellValue(rowValues.get(c));
            }
        }
        for (int c = 0; c < section.columns().size(); c++) {
            sheet.autoSizeColumn(c);
        }
        return currentRow;
    }

    private byte[] renderReportPdf(ReportDocument report) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 34, 34, 36, 36);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, PRIMARY);
            Font subtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 10, MUTED);
            Font sectionFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, SECONDARY);
            Font thFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font tdFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);

            doc.add(new Paragraph(report.churchName(), titleFont));
            doc.add(new Paragraph(report.title() + " · " + report.subtitle(), subtitleFont));

            for (ReportSection section : report.sections()) {
                Paragraph heading = new Paragraph(section.heading(), sectionFont);
                heading.setSpacingBefore(14);
                heading.setSpacingAfter(6);
                doc.add(heading);

                int colCount = Math.max(1, section.columns().size());
                PdfPTable table = new PdfPTable(colCount);
                table.setWidthPercentage(100);

                for (int c = 0; c < section.columns().size(); c++) {
                    PdfPCell cell = new PdfPCell(new Phrase(section.columns().get(c), thFont));
                    cell.setBackgroundColor(PRIMARY);
                    cell.setPadding(6f);
                    cell.setBorderColor(PRIMARY);
                    if (c < section.rightAlignColumns().size() && Boolean.TRUE.equals(section.rightAlignColumns().get(c))) {
                        cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    }
                    table.addCell(cell);
                }

                if (section.rows().isEmpty()) {
                    PdfPCell empty = new PdfPCell(new Phrase("No records found for this period.", subtitleFont));
                    empty.setColspan(colCount);
                    empty.setPadding(8f);
                    table.addCell(empty);
                } else {
                    for (int r = 0; r < section.rows().size(); r++) {
                        List<String> rowValues = section.rows().get(r);
                        for (int c = 0; c < colCount; c++) {
                            String val = c < rowValues.size() ? rowValues.get(c) : "";
                            PdfPCell cell = new PdfPCell(new Phrase(val, tdFont));
                            if (r % 2 == 1) cell.setBackgroundColor(ROW_ALT);
                            cell.setPadding(5.5f);
                            cell.setBorderColor(new Color(0xD8, 0xE1, 0xE8));
                            if (c < section.rightAlignColumns().size() && Boolean.TRUE.equals(section.rightAlignColumns().get(c))) {
                                cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                            }
                            table.addCell(cell);
                        }
                    }
                }
                doc.add(table);
            }

            Paragraph footer = new Paragraph(
                    "Generated " + DISPLAY_DATE.format(LocalDate.now()) + " · TUMSDA MIS Financial & Governance Report",
                    FontFactory.getFont(FontFactory.HELVETICA, 8, MUTED));
            footer.setSpacingBefore(16);
            doc.add(footer);
            doc.close();
            return out.toByteArray();
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate report PDF");
        }
    }

    private ReportSection givingByFundSection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        StringBuilder sql = new StringBuilder("""
                SELECT fund, currency, COUNT(*) AS entries,
                       COALESCE(SUM(CASE WHEN entry_type = 'RECEIPT' THEN amount ELSE 0 END), 0) AS gross,
                       COALESCE(SUM(CASE WHEN entry_type = 'REVERSAL' THEN -amount ELSE 0 END), 0) AS reversed,
                       COALESCE(SUM(amount), 0) AS net
                FROM contributions WHERE church_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(churchId);
        appendDate(sql, params, "received_on", from, to);
        sql.append(" GROUP BY fund, currency ORDER BY net DESC, fund");
        List<List<String>> rows = jdbcTemplate.query(sql.toString(), (rs, i) -> List.of(
                rs.getString("fund"),
                String.valueOf(rs.getLong("entries")),
                formatMoney(rs.getBigDecimal("gross").toPlainString(), rs.getString("currency")),
                formatMoney(rs.getBigDecimal("reversed").toPlainString(), rs.getString("currency")),
                formatMoney(rs.getBigDecimal("net").toPlainString(), rs.getString("currency"))
        ), params.toArray());
        return new ReportSection("Giving Summary by Fund",
                List.of("Fund", "Entries", "Gross (" + defaultCurrency + ")", "Reversed", "Net Total"),
                rows, List.of(false, true, true, true, true));
    }

    private ReportSection givingByMethodSection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        StringBuilder sql = new StringBuilder("""
                SELECT method, currency, COUNT(*) AS entries, COALESCE(SUM(amount), 0) AS net
                FROM contributions WHERE church_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(churchId);
        appendDate(sql, params, "received_on", from, to);
        sql.append(" GROUP BY method, currency ORDER BY net DESC");
        List<List<String>> rows = jdbcTemplate.query(sql.toString(), (rs, i) -> List.of(
                humanize(rs.getString("method")),
                String.valueOf(rs.getLong("entries")),
                formatMoney(rs.getBigDecimal("net").toPlainString(), rs.getString("currency"))
        ), params.toArray());
        return new ReportSection("Giving by Payment Method (" + defaultCurrency + ")",
                List.of("Payment Method", "Entries", "Net Received"),
                rows, List.of(false, true, true));
    }

    private ReportSection expensesByCategorySection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        StringBuilder sql = new StringBuilder("""
                SELECT category, currency, COUNT(*) AS claims,
                       COALESCE(SUM(CASE WHEN status = 'PAID' THEN amount ELSE 0 END), 0) AS paid,
                       COALESCE(SUM(CASE WHEN status IN ('PENDING', 'APPROVED') THEN amount ELSE 0 END), 0) AS open_amt
                FROM expenses WHERE church_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(churchId);
        appendDate(sql, params, "incurred_on", from, to);
        sql.append(" GROUP BY category, currency ORDER BY paid DESC, category");
        List<List<String>> rows = jdbcTemplate.query(sql.toString(), (rs, i) -> List.of(
                rs.getString("category"),
                String.valueOf(rs.getLong("claims")),
                formatMoney(rs.getBigDecimal("paid").toPlainString(), rs.getString("currency")),
                formatMoney(rs.getBigDecimal("open_amt").toPlainString(), rs.getString("currency"))
        ), params.toArray());
        return new ReportSection("Expenses by Category (" + defaultCurrency + ")",
                List.of("Category", "Claims", "Paid", "Pending / Approved"),
                rows, List.of(false, true, true, true));
    }

    private ReportSection incomeAndExpenditureSection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        BigDecimal income = sumDecimal("SELECT COALESCE(SUM(amount), 0) FROM contributions WHERE church_id = ?", "received_on", churchId, from, to);
        BigDecimal paidExpenses = sumDecimal("SELECT COALESCE(SUM(amount), 0) FROM expenses WHERE church_id = ? AND status = 'PAID'", "paid_on", churchId, from, to);
        BigDecimal approvedOpen = sumDecimal("SELECT COALESCE(SUM(amount), 0) FROM expenses WHERE church_id = ? AND status = 'APPROVED'", "incurred_on", churchId, from, to);
        BigDecimal surplus = income.subtract(paidExpenses);
        List<List<String>> rows = List.of(
                List.of("Net Tithes & Offerings Received", formatMoney(income.toPlainString(), defaultCurrency)),
                List.of("Total Paid Expenses", formatMoney(paidExpenses.toPlainString(), defaultCurrency)),
                List.of("Approved Unpaid Commitments", formatMoney(approvedOpen.toPlainString(), defaultCurrency)),
                List.of("Net Surplus / (Deficit)", formatMoney(surplus.toPlainString(), defaultCurrency))
        );
        return new ReportSection("Income & Expenditure Statement",
                List.of("Line Item", "Amount"), rows, List.of(false, true));
    }

    private ReportSection fundBalancesSection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.account_code, a.name, a.category,
                       COALESCE(SUM(CASE WHEN j.status = 'POSTED' THEN l.debit ELSE 0 END), 0) AS debits,
                       COALESCE(SUM(CASE WHEN j.status = 'POSTED' THEN l.credit ELSE 0 END), 0) AS credits
                FROM chart_accounts a
                LEFT JOIN journal_lines l ON l.church_id = a.church_id AND l.account_id = a.id
                LEFT JOIN journal_entries j ON j.church_id = l.church_id AND j.sequence_id = l.journal_sequence_id
                """);
        List<Object> params = new ArrayList<>();
        if (from != null) { sql.append(" AND j.entry_date >= ?"); params.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" AND j.entry_date <= ?"); params.add(Date.valueOf(to)); }
        sql.append(" WHERE a.church_id = ? AND a.active = TRUE AND a.category IN ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME')");
        params.add(churchId);
        sql.append(" GROUP BY a.account_code, a.name, a.category ORDER BY a.account_code");

        List<List<String>> rows = jdbcTemplate.query(sql.toString(), (rs, i) -> {
            BigDecimal debit = rs.getBigDecimal("debits");
            BigDecimal credit = rs.getBigDecimal("credits");
            String cat = rs.getString("category");
            BigDecimal balance = "ASSET".equals(cat) ? debit.subtract(credit) : credit.subtract(debit);
            return List.of(
                    rs.getString("account_code") + " · " + rs.getString("name"),
                    humanize(cat),
                    formatMoney(debit.toPlainString(), defaultCurrency),
                    formatMoney(credit.toPlainString(), defaultCurrency),
                    formatMoney(balance.toPlainString(), defaultCurrency)
            );
        }, params.toArray());
        return new ReportSection("Fund & Asset Account Balances",
                List.of("Account", "Category", "Debits", "Credits", "Net Balance"),
                rows, List.of(false, false, true, true, true));
    }

    private ReportSection budgetVsActualSection(String churchId, LocalDate from, LocalDate to, String defaultCurrency) {
        int targetYear = from != null ? from.getYear() : (to != null ? to.getYear() : LocalDate.now().getYear());
        LocalDate yrStart = from != null ? from : LocalDate.of(targetYear, 1, 1);
        LocalDate yrEnd = to != null ? to : LocalDate.of(targetYear, 12, 31);

        Map<String, BigDecimal> actualIncome = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT fund, COALESCE(SUM(amount), 0) AS total
                FROM contributions WHERE church_id = ? AND received_on BETWEEN ? AND ?
                GROUP BY fund
                """, rs -> {
            actualIncome.put(rs.getString("fund"), rs.getBigDecimal("total"));
        }, churchId, Date.valueOf(yrStart), Date.valueOf(yrEnd));

        Map<String, BigDecimal> actualExpense = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT category, COALESCE(SUM(amount), 0) AS total
                FROM expenses WHERE church_id = ? AND status = 'PAID' AND paid_on BETWEEN ? AND ?
                GROUP BY category
                """, rs -> {
            actualExpense.put(rs.getString("category"), rs.getBigDecimal("total"));
        }, churchId, Date.valueOf(yrStart), Date.valueOf(yrEnd));

        List<List<String>> rows = jdbcTemplate.query("""
                SELECT item_type, category_or_fund, annual_amount, currency
                FROM budgets WHERE church_id = ? AND budget_year = ?
                ORDER BY item_type, category_or_fund
                """, (rs, i) -> {
            String type = rs.getString("item_type");
            String key = rs.getString("category_or_fund");
            BigDecimal budget = rs.getBigDecimal("annual_amount");
            String cur = rs.getString("currency");
            BigDecimal actual = "INCOME".equals(type)
                    ? actualIncome.getOrDefault(key, BigDecimal.ZERO)
                    : actualExpense.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal variance = "INCOME".equals(type) ? actual.subtract(budget) : budget.subtract(actual);
            return List.of(
                    humanize(type),
                    key,
                    formatMoney(budget.toPlainString(), cur),
                    formatMoney(actual.toPlainString(), cur),
                    formatMoney(variance.toPlainString(), cur)
            );
        }, churchId, targetYear);

        return new ReportSection("Budget vs Actual (" + targetYear + " · " + defaultCurrency + ")",
                List.of("Type", "Fund / Category", "Budget", "Actual", "Variance"),
                rows, List.of(false, false, true, true, true));
    }

    private ReportSection attendanceTrendSection(String churchId, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("""
                SELECT s.held_on, s.title, COUNT(a.id) AS marked,
                       COALESCE(SUM(CASE WHEN a.status = 'PRESENT' THEN 1 ELSE 0 END), 0) AS present_cnt
                FROM attendance_sessions s
                LEFT JOIN attendance_entries a ON a.church_id = s.church_id AND a.session_sequence_id = s.sequence_id
                WHERE s.church_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(churchId);
        appendDate(sql, params, "s.held_on", from, to);
        sql.append(" GROUP BY s.sequence_id, s.held_on, s.title ORDER BY s.held_on DESC LIMIT 100");
        List<List<String>> rows = jdbcTemplate.query(sql.toString(), (rs, i) -> {
            long marked = rs.getLong("marked");
            long present = rs.getLong("present_cnt");
            String pct = marked == 0 ? "—" : Math.round((present * 100.0) / marked) + "%";
            return List.of(
                    DISPLAY_DATE.format(rs.getDate("held_on").toLocalDate()),
                    rs.getString("title"),
                    String.valueOf(marked),
                    String.valueOf(present),
                    pct
            );
        }, params.toArray());
        return new ReportSection("Attendance Trend",
                List.of("Date", "Session", "Marked", "Present", "Rate"),
                rows, List.of(false, false, true, true, true));
    }

    private ReportSection membershipSection(String churchId, LocalDate from, LocalDate to) {
        long activeTotal = countScalar("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE", churchId);
        long baptized = countScalar("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE AND baptism_status = 'BAPTIZED'", churchId);
        long notBaptized = countScalar("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE AND baptism_status = 'NOT_BAPTIZED'", churchId);
        long unconfirmed = countScalar("SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE AND baptism_status = 'UNCONFIRMED'", churchId);
        long joinedInPeriod = (from != null && to != null)
                ? countScalar("SELECT COUNT(*) FROM memberships WHERE church_id = ? AND membership_date BETWEEN ? AND ?",
                churchId, Date.valueOf(from), Date.valueOf(to))
                : countScalar("SELECT COUNT(*) FROM memberships WHERE church_id = ? AND membership_date IS NOT NULL", churchId);

        List<List<String>> rows = List.of(
                List.of("Active Church Members", String.valueOf(activeTotal)),
                List.of("Baptized Members", String.valueOf(baptized)),
                List.of("Not Yet Baptized", String.valueOf(notBaptized)),
                List.of("Baptism Unconfirmed", String.valueOf(unconfirmed)),
                List.of("Memberships Dated in Period", String.valueOf(joinedInPeriod))
        );
        return new ReportSection("Membership Summary",
                List.of("Indicator", "Count"), rows, List.of(false, true));
    }

    private BigDecimal sumDecimal(String baseSql, String dateColumn, String churchId, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder(baseSql);
        List<Object> params = new ArrayList<>();
        params.add(churchId);
        appendDate(sql, params, dateColumn, from, to);
        BigDecimal value = jdbcTemplate.queryForObject(sql.toString(), BigDecimal.class, params.toArray());
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY) : value.setScale(2, RoundingMode.HALF_UP);
    }

    private long countScalar(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    private void appendDate(StringBuilder sql, List<Object> params, String column, LocalDate from, LocalDate to) {
        if (from != null) {
            sql.append(" AND ").append(column).append(" >= ?");
            params.add(Date.valueOf(from));
        }
        if (to != null) {
            sql.append(" AND ").append(column).append(" <= ?");
            params.add(Date.valueOf(to));
        }
    }

    private ChurchMeta churchMeta(String churchId) {
        List<ChurchMeta> rows = jdbcTemplate.query("""
                SELECT name, phone, email, address, default_currency FROM churches WHERE id = ?
                """, (rs, i) -> new ChurchMeta(
                rs.getString("name"),
                rs.getString("phone"),
                rs.getString("email"),
                rs.getString("address"),
                rs.getString("default_currency")
        ), churchId);
        if (rows.isEmpty()) {
            return new ChurchMeta("TUMSDA Church", null, null, null, "KES");
        }
        return rows.getFirst();
    }

    private void addReceiptRow(PdfPTable table, String label, String value, Font labelFont, Font valFont) {
        PdfPCell c1 = new PdfPCell(new Phrase(label, labelFont));
        c1.setBorderColor(new Color(0xD8, 0xE1, 0xE8));
        c1.setBackgroundColor(ROW_ALT);
        c1.setPadding(6f);
        PdfPCell c2 = new PdfPCell(new Phrase(value, valFont));
        c2.setBorderColor(new Color(0xD8, 0xE1, 0xE8));
        c2.setPadding(6f);
        table.addCell(c1);
        table.addCell(c2);
    }

    private String formatMoney(String amount, String currency) {
        BigDecimal value = new BigDecimal(amount).setScale(2, RoundingMode.HALF_UP);
        DecimalFormat fmt = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return (currency == null ? "KES" : currency.toUpperCase(Locale.ROOT)) + " " + fmt.format(value);
    }

    private String humanize(String raw) {
        if (raw == null || raw.isBlank()) return "—";
        String lower = raw.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    public enum ReportTemplate {
        GIVING_SUMMARY("Giving Summary"),
        EXPENSES_BY_CATEGORY("Expenses by Category"),
        INCOME_AND_EXPENDITURE("Income & Expenditure"),
        FUND_BALANCES("Fund Balances"),
        BUDGET_VS_ACTUAL("Budget vs Actual"),
        MONTHLY_BOARD_PACK("Monthly Board Pack"),
        ATTENDANCE_TREND("Attendance Trend"),
        MEMBERSHIP("Membership Report");

        private final String title;
        ReportTemplate(String title) { this.title = title; }
        public String title() { return title; }
    }

    public record ReportSection(
            String heading,
            List<String> columns,
            List<List<String>> rows,
            List<Boolean> rightAlignColumns
    ) { }

    public record ReportDocument(
            ReportTemplate template,
            String title,
            String subtitle,
            String churchName,
            String defaultCurrency,
            LocalDate fromDate,
            LocalDate toDate,
            Instant generatedAt,
            List<ReportSection> sections
    ) { }

    private record ChurchMeta(String name, String phone, String email, String address, String currency) { }
}
