package org.tumsda.tdcmis.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class FinancePostingService {
    private final JdbcTemplate jdbcTemplate;

    public FinancePostingService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<SourceAccountMapping> mappings(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT m.id, m.mapping_type, m.source_key, a.id AS account_id, a.account_code,
                       a.name AS account_name, a.category AS account_category
                FROM finance_source_mappings m
                JOIN chart_accounts a ON a.church_id = m.church_id AND a.id = m.account_id
                WHERE m.church_id = ? ORDER BY m.mapping_type, m.source_key
                """, (result, row) -> new SourceAccountMapping(result.getString("id"),
                MappingType.valueOf(result.getString("mapping_type")), result.getString("source_key"),
                result.getString("account_id"), result.getString("account_code"),
                result.getString("account_name"), result.getString("account_category")), principal.churchId());
    }

    @Transactional
    public SourceAccountMapping setMapping(AppPrincipal principal, MappingRequest request, String remoteIp) {
        String sourceKey = request.sourceKey().trim();
        List<String> categories = jdbcTemplate.query("""
                SELECT category FROM chart_accounts
                WHERE church_id = ? AND id = ? AND active = TRUE
                """, (result, row) -> result.getString("category"), principal.churchId(), request.accountId());
        if (categories.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Active account not found");
        if (!request.type().accepts(categories.getFirst())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The selected account category is not valid for this source mapping");
        }

        String mappingId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO finance_source_mappings
                    (id, church_id, mapping_type, source_key, account_id, created_by_user_id, updated_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE account_id = VALUES(account_id), updated_by_user_id = VALUES(updated_by_user_id),
                    updated_at = CURRENT_TIMESTAMP
                """, mappingId, principal.churchId(), request.type().name(), sourceKey,
                request.accountId(), principal.id(), principal.id());
        String savedId = jdbcTemplate.queryForObject("""
                SELECT id FROM finance_source_mappings
                WHERE church_id = ? AND mapping_type = ? AND source_key = ?
                """, String.class, principal.churchId(), request.type().name(), sourceKey);
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'FINANCE_SOURCE_MAPPING_SET', 'FINANCE_MAPPING', ?, ?)
                """, principal.churchId(), principal.id(), savedId, remoteIp);
        return mappings(principal).stream().filter(mapping -> mapping.id().equals(savedId)).findFirst().orElseThrow();
    }

    @Transactional
    public void postContribution(AppPrincipal principal, String contributionId, String fund, ContributionMethod method,
                                 String currency, java.time.LocalDate receivedOn, BigDecimal amount,
                                 String reference, String remoteIp) {
        String debitAccount = mappedAccount(principal.churchId(), MappingType.PAYMENT_METHOD_ASSET, method.name());
        String creditAccount = mappedAccount(principal.churchId(), MappingType.FUND_CREDIT, fund);
        createPostedJournal(principal, "CONTRIBUTION", contributionId, receivedOn, currency, reference,
                "Contribution received · " + fund, debitAccount, creditAccount, amount, remoteIp);
    }

    @Transactional
    public void reverseContribution(AppPrincipal principal, String originalContributionId, String reversalId,
                                    java.time.LocalDate reversalDate, String reason, String remoteIp) {
        List<OriginalJournal> journals = jdbcTemplate.query("""
                SELECT sequence_id, id, currency, reference, status
                FROM journal_entries
                WHERE church_id = ? AND source_entity_type = 'CONTRIBUTION' AND source_entity_id = ?
                FOR UPDATE
                """, (result, row) -> new OriginalJournal(result.getLong("sequence_id"), result.getString("id"),
                result.getString("currency"), result.getString("reference"), result.getString("status")),
                principal.churchId(), originalContributionId);
        if (journals.isEmpty() || !"POSTED".equals(journals.getFirst().status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The original contribution has no posted ledger entry and cannot be reversed in the ledger");
        }
        OriginalJournal original = journals.getFirst();
        List<OriginalLine> lines = jdbcTemplate.query("""
                SELECT account_id, debit, credit, description
                FROM journal_lines WHERE church_id = ? AND journal_sequence_id = ? ORDER BY line_number
                """, (result, row) -> new OriginalLine(result.getString("account_id"),
                result.getBigDecimal("debit"), result.getBigDecimal("credit"), result.getString("description")),
                principal.churchId(), original.sequenceId());
        if (lines.size() < 2) throw new ResponseStatusException(HttpStatus.CONFLICT, "Original contribution journal is incomplete");

        String journalId = UUID.randomUUID().toString();
        insertPostedHeader(principal, journalId, "CONTRIBUTION_REVERSAL", reversalId, reversalDate,
                original.currency(), original.reference(), "Contribution reversal · " + reason);
        long sequenceId = sequenceId(principal.churchId(), journalId);
        for (int index = 0; index < lines.size(); index++) {
            OriginalLine line = lines.get(index);
            insertLine(principal.churchId(), sequenceId, index + 1, line.accountId(), line.description(),
                    line.credit(), line.debit());
        }
        writePostingAudit(principal, journalId, "CONTRIBUTION_REVERSAL_POSTED", remoteIp);
    }

    @Transactional
    public void postPaidExpense(AppPrincipal principal, String expenseId, String category, String description,
                                String currency, java.time.LocalDate paidOn, BigDecimal amount,
                                ContributionMethod method, String remoteIp) {
        String debitAccount = mappedAccount(principal.churchId(), MappingType.EXPENSE_CATEGORY_DEBIT, category);
        String creditAccount = mappedAccount(principal.churchId(), MappingType.PAYMENT_METHOD_ASSET, method.name());
        createPostedJournal(principal, "EXPENSE_PAYMENT", expenseId, paidOn, currency, null,
                "Expense paid · " + description, debitAccount, creditAccount, amount, remoteIp);
    }

    private String mappedAccount(String churchId, MappingType type, String sourceKey) {
        List<String> accounts = jdbcTemplate.query("""
                SELECT a.id
                FROM finance_source_mappings m
                JOIN chart_accounts a ON a.church_id = m.church_id AND a.id = m.account_id
                WHERE m.church_id = ? AND m.mapping_type = ? AND m.source_key = ? AND a.active = TRUE
                """, (result, row) -> result.getString("id"), churchId, type.name(), sourceKey.trim());
        if (accounts.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No active finance account is mapped for " + type.label() + " ‘" + sourceKey + "’. Configure it in General ledger → Source mappings.");
        }
        return accounts.getFirst();
    }

    private void createPostedJournal(AppPrincipal principal, String sourceType, String sourceId,
                                     java.time.LocalDate entryDate, String currency, String reference,
                                     String description, String debitAccount, String creditAccount,
                                     BigDecimal amount, String remoteIp) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ledger posting amount must be positive with at most two decimal places");
        }
        String journalId = UUID.randomUUID().toString();
        insertPostedHeader(principal, journalId, sourceType, sourceId, entryDate, currency, reference, description);
        long sequenceId = sequenceId(principal.churchId(), journalId);
        String lineDescription = limit(description, 500);
        insertLine(principal.churchId(), sequenceId, 1, debitAccount, lineDescription, amount, BigDecimal.ZERO.setScale(2));
        insertLine(principal.churchId(), sequenceId, 2, creditAccount, lineDescription, BigDecimal.ZERO.setScale(2), amount);
        writePostingAudit(principal, journalId, sourceType + "_POSTED", remoteIp);
    }

    private void insertPostedHeader(AppPrincipal principal, String journalId, String sourceType, String sourceId,
                                    java.time.LocalDate entryDate, String currency, String reference, String description) {
        jdbcTemplate.update("""
                INSERT INTO journal_entries
                    (id, church_id, entry_date, currency, reference, description, status,
                     created_by_user_id, posted_by_user_id, posted_at, source_entity_type, source_entity_id)
                VALUES (?, ?, ?, ?, ?, ?, 'POSTED', ?, ?, CURRENT_TIMESTAMP, ?, ?)
                """, journalId, principal.churchId(), Date.valueOf(entryDate), currency, reference,
                limit(description, 1000), principal.id(), principal.id(), sourceType, sourceId);
    }

    private long sequenceId(String churchId, String journalId) {
        Long sequenceId = jdbcTemplate.queryForObject("""
                SELECT sequence_id FROM journal_entries WHERE id = ? AND church_id = ?
                """, Long.class, journalId, churchId);
        if (sequenceId == null) throw new IllegalStateException("Posted journal was not created");
        return sequenceId;
    }

    private void insertLine(String churchId, long sequenceId, int lineNumber, String accountId,
                            String description, BigDecimal debit, BigDecimal credit) {
        jdbcTemplate.update("""
                INSERT INTO journal_lines (id, church_id, journal_sequence_id, account_id, line_number, description, debit, credit)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), churchId, sequenceId, accountId, lineNumber,
                description, debit, credit);
    }

    private void writePostingAudit(AppPrincipal principal, String journalId, String action, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, 'JOURNAL', ?, ?)
                """, principal.churchId(), principal.id(), action, journalId, remoteIp);
    }

    private String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    @Transactional
    public StandardTemplateResult applyStandardTemplate(AppPrincipal principal, String remoteIp) {
        record AccountSpec(String code, String name, String category) { }
        record MappingSpec(MappingType type, String sourceKey, String accountCode) { }

        List<AccountSpec> standardAccounts = List.of(
                new AccountSpec("1010", "Cash on Hand", "ASSET"),
                new AccountSpec("1020", "Main Church Bank Account", "ASSET"),
                new AccountSpec("1030", "M-Pesa Paybill / Till", "ASSET"),
                new AccountSpec("4010", "Tithe Income", "INCOME"),
                new AccountSpec("4020", "Combined Offering", "INCOME"),
                new AccountSpec("4030", "Local Church Budget Income", "INCOME"),
                new AccountSpec("4040", "Building & Development Fund", "INCOME"),
                new AccountSpec("4050", "Missions & Evangelism", "INCOME"),
                new AccountSpec("4060", "Welfare & Benevolence Fund", "INCOME"),
                new AccountSpec("4070", "Youth Ministry Fund", "INCOME"),
                new AccountSpec("4080", "Sabbath School Fund", "INCOME"),
                new AccountSpec("4090", "Other Designated Giving", "INCOME"),
                new AccountSpec("5010", "Utilities & Facilities", "EXPENSE"),
                new AccountSpec("5020", "Maintenance & Repairs", "EXPENSE"),
                new AccountSpec("5030", "Ministry Supplies", "EXPENSE"),
                new AccountSpec("5040", "Welfare & Benevolence Assistance", "EXPENSE"),
                new AccountSpec("5050", "Travel & Transport", "EXPENSE"),
                new AccountSpec("5060", "Equipment & Sound", "EXPENSE"),
                new AccountSpec("5070", "Church Administration", "EXPENSE"),
                new AccountSpec("5080", "Events & Hospitality", "EXPENSE"),
                new AccountSpec("5090", "Other Operating Expenses", "EXPENSE")
        );

        int accountsCreated = 0;
        for (AccountSpec spec : standardAccounts) {
            List<String> existing = jdbcTemplate.query("""
                    SELECT id FROM chart_accounts WHERE church_id = ? AND account_code = ?
                    """, (rs, row) -> rs.getString("id"), principal.churchId(), spec.code());
            if (existing.isEmpty()) {
                jdbcTemplate.update("""
                        INSERT INTO chart_accounts (id, church_id, account_code, name, category, created_by_user_id)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID().toString(), principal.churchId(), spec.code(), spec.name(),
                        spec.category(), principal.id());
                accountsCreated++;
            } else {
                jdbcTemplate.update("""
                        UPDATE chart_accounts SET active = TRUE WHERE church_id = ? AND id = ?
                        """, principal.churchId(), existing.getFirst());
            }
        }

        List<MappingSpec> standardMappings = List.of(
                new MappingSpec(MappingType.PAYMENT_METHOD_ASSET, "CASH", "1010"),
                new MappingSpec(MappingType.PAYMENT_METHOD_ASSET, "BANK_TRANSFER", "1020"),
                new MappingSpec(MappingType.PAYMENT_METHOD_ASSET, "CHEQUE", "1020"),
                new MappingSpec(MappingType.PAYMENT_METHOD_ASSET, "OTHER", "1020"),
                new MappingSpec(MappingType.PAYMENT_METHOD_ASSET, "MOBILE_MONEY", "1030"),
                new MappingSpec(MappingType.FUND_CREDIT, "Tithe", "4010"),
                new MappingSpec(MappingType.FUND_CREDIT, "Combined Offering", "4020"),
                new MappingSpec(MappingType.FUND_CREDIT, "Local Church Budget", "4030"),
                new MappingSpec(MappingType.FUND_CREDIT, "Building Fund", "4040"),
                new MappingSpec(MappingType.FUND_CREDIT, "Missions", "4050"),
                new MappingSpec(MappingType.FUND_CREDIT, "Welfare & Benevolence", "4060"),
                new MappingSpec(MappingType.FUND_CREDIT, "Youth Ministry", "4070"),
                new MappingSpec(MappingType.FUND_CREDIT, "Sabbath School", "4080"),
                new MappingSpec(MappingType.FUND_CREDIT, "Other", "4090"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Utilities", "5010"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Maintenance & Repairs", "5020"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Ministry Supplies", "5030"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Welfare & Benevolence", "5040"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Travel & Transport", "5050"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Equipment & Sound", "5060"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Administration", "5070"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Events & Hospitality", "5080"),
                new MappingSpec(MappingType.EXPENSE_CATEGORY_DEBIT, "Other", "5090")
        );

        int mappingsCreated = 0;
        for (MappingSpec spec : standardMappings) {
            Integer count = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM finance_source_mappings
                    WHERE church_id = ? AND mapping_type = ? AND source_key = ?
                    """, Integer.class, principal.churchId(), spec.type().name(), spec.sourceKey());
            if (count == null || count == 0) {
                List<String> accountIds = jdbcTemplate.query("""
                        SELECT id FROM chart_accounts WHERE church_id = ? AND account_code = ? AND active = TRUE
                        """, (rs, row) -> rs.getString("id"), principal.churchId(), spec.accountCode());
                if (!accountIds.isEmpty()) {
                    jdbcTemplate.update("""
                            INSERT INTO finance_source_mappings
                                (id, church_id, mapping_type, source_key, account_id, created_by_user_id, updated_by_user_id)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """, UUID.randomUUID().toString(), principal.churchId(), spec.type().name(), spec.sourceKey(),
                            accountIds.getFirst(), principal.id(), principal.id());
                    mappingsCreated++;
                }
            }
        }

        Integer totalAccounts = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chart_accounts WHERE church_id = ? AND active = TRUE",
                Integer.class, principal.churchId());
        Integer totalMappings = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM finance_source_mappings WHERE church_id = ?",
                Integer.class, principal.churchId());

        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'FINANCE_STANDARD_TEMPLATE_APPLIED', 'FINANCE_TEMPLATE', ?, ?)
                """, principal.churchId(), principal.id(), principal.churchId(), remoteIp);

        return new StandardTemplateResult(
                accountsCreated,
                mappingsCreated,
                totalAccounts == null ? 0 : totalAccounts,
                totalMappings == null ? 0 : totalMappings
        );
    }

    public enum MappingType {
        FUND_CREDIT("giving fund credit", "INCOME", "LIABILITY", "EQUITY"),
        PAYMENT_METHOD_ASSET("payment method asset", "ASSET"),
        EXPENSE_CATEGORY_DEBIT("expense category debit", "EXPENSE");

        private final String label;
        private final List<String> categories;

        MappingType(String label, String... categories) {
            this.label = label;
            this.categories = List.of(categories);
        }

        public boolean accepts(String category) { return categories.contains(category); }
        public String label() { return label; }
    }

    public record MappingRequest(MappingType type, String sourceKey, String accountId) { }
    public record SourceAccountMapping(String id, MappingType type, String sourceKey, String accountId,
                                       String accountCode, String accountName, String accountCategory) { }
    public record StandardTemplateResult(int accountsCreated, int mappingsCreated, int totalAccounts, int totalMappings) { }
    private record OriginalJournal(long sequenceId, String id, String currency, String reference, String status) { }
    private record OriginalLine(String accountId, BigDecimal debit, BigDecimal credit, String description) { }
}