package org.tumsda.tdcmis.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.util.List;
import java.util.Locale;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class SetupService {
    private final JdbcTemplate jdbcTemplate;

    public SetupService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public SetupStatus status(AppPrincipal principal) {
        List<ChurchRow> churches = jdbcTemplate.query("""
                SELECT code, name, phone, email, address, default_currency, currency_confirmed, profile_completed
                FROM churches WHERE id = ?
                """, (result, row) -> new ChurchRow(
                result.getString("code"),
                result.getString("name"),
                result.getString("phone"),
                result.getString("email"),
                result.getString("address"),
                result.getString("default_currency"),
                result.getBoolean("currency_confirmed"),
                result.getBoolean("profile_completed")
        ), principal.churchId());
        if (churches.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Church workspace not found");
        }
        ChurchRow church = churches.getFirst();

        int accountCount = count("""
                SELECT COUNT(*) FROM chart_accounts WHERE church_id = ? AND active = TRUE
                """, principal.churchId());
        int fundMappingCount = count("""
                SELECT COUNT(*) FROM finance_source_mappings WHERE church_id = ? AND mapping_type = 'FUND_CREDIT'
                """, principal.churchId());
        int paymentMappingCount = count("""
                SELECT COUNT(*) FROM finance_source_mappings WHERE church_id = ? AND mapping_type = 'PAYMENT_METHOD_ASSET'
                """, principal.churchId());
        int expenseMappingCount = count("""
                SELECT COUNT(*) FROM finance_source_mappings WHERE church_id = ? AND mapping_type = 'EXPENSE_CATEGORY_DEBIT'
                """, principal.churchId());
        int activeMemberCount = count("""
                SELECT COUNT(*) FROM people WHERE church_id = ? AND active = TRUE
                """, principal.churchId());
        int contributionCount = count("""
                SELECT COUNT(*) FROM contributions WHERE church_id = ? AND amount > 0
                """, principal.churchId());

        boolean givingMappingsReady = fundMappingCount > 0 && paymentMappingCount > 0;
        boolean expenseMappingsReady = expenseMappingCount > 0 && paymentMappingCount > 0;
        boolean checklistComplete = church.profileCompleted()
                && church.currencyConfirmed()
                && accountCount > 0
                && givingMappingsReady
                && activeMemberCount > 0
                && contributionCount > 0;

        return new SetupStatus(
                church.code(),
                church.name(),
                church.phone(),
                church.email(),
                church.address(),
                church.defaultCurrency(),
                church.profileCompleted(),
                church.currencyConfirmed(),
                accountCount,
                fundMappingCount,
                paymentMappingCount,
                expenseMappingCount,
                givingMappingsReady,
                expenseMappingsReady,
                activeMemberCount,
                contributionCount,
                checklistComplete
        );
    }

    @Transactional
    public SetupStatus updateProfile(AppPrincipal principal, ProfileUpdateRequest request, String remoteIp) {
        String normalizedCurrency = request.defaultCurrency() == null || request.defaultCurrency().isBlank()
                ? null
                : request.defaultCurrency().trim().toUpperCase(Locale.ROOT);
        int updated;
        if (normalizedCurrency != null) {
            updated = jdbcTemplate.update("""
                    UPDATE churches
                    SET name = ?, phone = ?, email = ?, address = ?,
                        default_currency = ?, currency_confirmed = TRUE, profile_completed = TRUE
                    WHERE id = ?
                    """, request.churchName().trim(), nullable(request.phone()), nullable(request.email()),
                    nullable(request.address()), normalizedCurrency, principal.churchId());
        } else {
            updated = jdbcTemplate.update("""
                    UPDATE churches
                    SET name = ?, phone = ?, email = ?, address = ?,
                        currency_confirmed = CASE WHEN ? THEN TRUE ELSE currency_confirmed END,
                        profile_completed = TRUE
                    WHERE id = ?
                    """, request.churchName().trim(), nullable(request.phone()), nullable(request.email()),
                    nullable(request.address()), request.confirmCurrency(), principal.churchId());
        }
        if (updated == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Church workspace not found");
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'CHURCH_PROFILE_UPDATED', 'CHURCH', ?, ?)
                """, principal.churchId(), principal.id(), principal.churchId(), remoteIp);
        return status(principal);
    }

    @Transactional
    public SetupStatus updateCurrency(AppPrincipal principal, String currency, String remoteIp) {
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        int updated = jdbcTemplate.update("""
                UPDATE churches SET default_currency = ?, currency_confirmed = TRUE WHERE id = ?
                """, normalized, principal.churchId());
        if (updated == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Church workspace not found");
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'CHURCH_CURRENCY_CONFIRMED', 'CHURCH', ?, ?)
                """, principal.churchId(), principal.id(), principal.churchId(), remoteIp);
        return status(principal);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record ChurchRow(
            String code,
            String name,
            String phone,
            String email,
            String address,
            String defaultCurrency,
            boolean currencyConfirmed,
            boolean profileCompleted
    ) { }

    public record ProfileUpdateRequest(
            String churchName,
            String phone,
            String email,
            String address,
            String defaultCurrency,
            boolean confirmCurrency
    ) { }

    public record SetupStatus(
            String churchCode,
            String churchName,
            String phone,
            String email,
            String address,
            String defaultCurrency,
            boolean profileCompleted,
            boolean currencyConfirmed,
            int accountCount,
            int fundMappingCount,
            int paymentMappingCount,
            int expenseMappingCount,
            boolean givingMappingsReady,
            boolean expenseMappingsReady,
            int activeMemberCount,
            int contributionCount,
            boolean checklistComplete
    ) { }
}
