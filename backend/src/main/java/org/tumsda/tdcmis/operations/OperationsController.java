package org.tumsda.tdcmis.operations;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.giving.ContributionMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@Validated
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class OperationsController {
    private final OperationsService operationsService;

    public OperationsController(OperationsService operationsService) {
        this.operationsService = operationsService;
    }

    @GetMapping("/api/v1/finance/accounts")
    @PreAuthorize("hasAuthority('finance.read')")
    public List<OperationsService.AccountRecord> accounts(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.accounts(principal);
    }

    @PostMapping("/api/v1/finance/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('finance.write')")
    public OperationsService.AccountRecord createAccount(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody AccountPayload payload, HttpServletRequest request) {
        return operationsService.createAccount(principal,
                new OperationsService.AccountRequest(payload.code(), payload.name(), payload.category()), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/finance/source-mappings")
    @PreAuthorize("hasAuthority('finance.read')")
    public List<FinancePostingService.SourceAccountMapping> sourceMappings(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.sourceMappings(principal);
    }

    @PutMapping("/api/v1/finance/source-mappings")
    @PreAuthorize("hasAuthority('finance.write')")
    public FinancePostingService.SourceAccountMapping setSourceMapping(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody SourceMappingPayload payload, HttpServletRequest request) {
        return operationsService.setSourceMapping(principal,
                new FinancePostingService.MappingRequest(payload.type(), payload.sourceKey(), payload.accountId()), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/finance/standard-template")
    @PreAuthorize("hasAuthority('finance.write')")
    public FinancePostingService.StandardTemplateResult applyStandardTemplate(
            @AuthenticationPrincipal AppPrincipal principal,
            HttpServletRequest request) {
        return operationsService.applyStandardChurchTemplate(principal, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/finance/journals")
    @PreAuthorize("hasAuthority('finance.read')")
    public List<OperationsService.JournalRecord> journals(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.journals(principal);
    }

    @PostMapping("/api/v1/finance/journals")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('finance.write')")
    public OperationsService.JournalRecord createJournal(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody JournalPayload payload, HttpServletRequest request) {
        return operationsService.createJournal(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/finance/journals/{id}/post")
    @PreAuthorize("hasAuthority('finance.post')")
    public OperationsService.JournalRecord postJournal(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return operationsService.postJournal(principal, id, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/finance/ledger")
    @PreAuthorize("hasAuthority('finance.read')")
    public List<OperationsService.LedgerLine> ledger(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam @NotBlank String accountId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        validatePeriod(from, to);
        return operationsService.ledger(principal, accountId, from, to);
    }

    @GetMapping("/api/v1/expenses")
    @PreAuthorize("hasAuthority('expenses.read')")
    public List<OperationsService.ExpenseRecord> expenses(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        validatePeriod(from, to);
        return operationsService.expenses(principal, from, to);
    }

    @PostMapping("/api/v1/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('expenses.write')")
    public OperationsService.ExpenseRecord createExpense(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ExpensePayload payload, HttpServletRequest request) {
        return operationsService.createExpense(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/expenses/{id}/decision")
    @PreAuthorize("hasAuthority('expenses.approve')")
    public OperationsService.ExpenseRecord decideExpense(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @Valid @RequestBody ExpenseDecisionPayload payload, HttpServletRequest request) {
        return operationsService.decideExpense(principal, id,
                new OperationsService.ExpenseDecision(payload.status(), payload.note(), payload.expectedVersion()), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/expenses/{id}/pay")
    @PreAuthorize("hasAuthority('expenses.pay')")
    public OperationsService.ExpenseRecord payExpense(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @Valid @RequestBody ExpensePaymentPayload payload, HttpServletRequest request) {
        return operationsService.payExpense(principal, id,
                new OperationsService.ExpensePayment(payload.paidOn(), payload.method(), payload.expectedVersion()), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/finance/periods/closes")
    @PreAuthorize("hasAuthority('finance.read')")
    public List<PeriodControlService.PeriodCloseRecord> periodCloses(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.periodCloses(principal);
    }

    @PostMapping("/api/v1/finance/periods/close")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('finance.post')")
    public PeriodControlService.PeriodCloseRecord closePeriod(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody PeriodClosePayload payload, HttpServletRequest request) {
        return operationsService.closePeriod(principal,
                new PeriodControlService.ClosePeriodRequest(payload.label(), payload.periodStart(), payload.periodEnd(), payload.notes()),
                request.getRemoteAddr());
    }

    @PostMapping("/api/v1/finance/periods/{id}/reopen")
    @PreAuthorize("hasAuthority('finance.post')")
    public PeriodControlService.PeriodCloseRecord reopenPeriod(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return operationsService.reopenPeriod(principal, id, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/finance/budgets")
    @PreAuthorize("hasAnyAuthority('finance.read', 'reports.read')")
    public List<OperationsService.BudgetRecord> budgets(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "2026") int year) {
        return operationsService.budgets(principal, year);
    }

    @PutMapping("/api/v1/finance/budgets")
    @PreAuthorize("hasAuthority('finance.write')")
    public OperationsService.BudgetRecord upsertBudget(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody BudgetPayload payload, HttpServletRequest request) {
        return operationsService.upsertBudget(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/finance/budgets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('finance.write')")
    public void deleteBudget(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        operationsService.deleteBudget(principal, id, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/approvals/pending")
    @PreAuthorize("hasAnyAuthority('expenses.approve', 'expenses.pay', 'finance.post')")
    public OperationsService.PendingApprovalsResponse pendingApprovals(
            @AuthenticationPrincipal AppPrincipal principal,
            org.springframework.security.core.Authentication authentication) {
        var authorities = authentication.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());
        return operationsService.pendingApprovals(
                principal,
                authorities.contains("expenses.approve"),
                authorities.contains("expenses.pay"),
                authorities.contains("finance.post"));
    }

    @GetMapping("/api/v1/attendance/sessions")
    @PreAuthorize("hasAuthority('attendance.read')")
    public List<OperationsService.AttendanceSession> attendanceSessions(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.attendanceSessions(principal);
    }

    @GetMapping("/api/v1/attendance/people")
    @PreAuthorize("hasAuthority('attendance.read')")
    public List<OperationsService.DirectoryPerson> attendanceDirectory(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.attendanceDirectory(principal);
    }

    @PostMapping("/api/v1/attendance/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('attendance.write')")
    public OperationsService.AttendanceSession createAttendanceSession(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody AttendanceSessionPayload payload, HttpServletRequest request) {
        return operationsService.createAttendanceSession(principal,
                new OperationsService.AttendanceSessionRequest(payload.title(), payload.heldOn(), payload.notes(), payload.ministryId()),
                request.getRemoteAddr());
    }

    @GetMapping("/api/v1/attendance/sessions/{id}/people")
    @PreAuthorize("hasAuthority('attendance.read')")
    public List<OperationsService.AttendancePerson> attendancePeople(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id) {
        return operationsService.attendancePeople(principal, id);
    }

    @PostMapping("/api/v1/attendance/sessions/{id}/entries")
    @PreAuthorize("hasAuthority('attendance.write')")
    public OperationsService.AttendanceSession recordAttendance(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @Valid @RequestBody AttendanceEntryPayload payload, HttpServletRequest request) {
        return operationsService.recordAttendance(principal, id,
                new OperationsService.AttendanceEntryRequest(payload.personId(), payload.status()), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/attendance/sessions/{id}/mark-all-present")
    @PreAuthorize("hasAuthority('attendance.write')")
    public OperationsService.AttendanceSession markAllPresent(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return operationsService.markAllPresent(principal, id, request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/attendance/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('attendance.write')")
    public void deleteAttendanceSession(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        operationsService.deleteAttendanceSession(principal, id, request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/attendance/sessions/{id}/entries/{personId}")
    @PreAuthorize("hasAuthority('attendance.write')")
    public OperationsService.AttendanceSession deleteAttendanceEntry(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @PathVariable String personId, HttpServletRequest request) {
        return operationsService.deleteAttendanceEntry(principal, id, personId, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/assets")
    @PreAuthorize("hasAuthority('assets.read')")
    public List<OperationsService.AssetRecord> assets(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.assets(principal);
    }

    @PostMapping("/api/v1/assets")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('assets.write')")
    public OperationsService.AssetRecord createAsset(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody AssetPayload payload, HttpServletRequest request) {
        return operationsService.createAsset(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PutMapping("/api/v1/assets/{id}")
    @PreAuthorize("hasAuthority('assets.write')")
    public OperationsService.AssetRecord updateAsset(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
            @Valid @RequestBody AssetUpdatePayload payload, HttpServletRequest request) {
        return operationsService.updateAsset(principal, id,
                new OperationsService.AssetUpdateRequest(payload.condition(), payload.location(), payload.active()), request.getRemoteAddr());
    }

    @GetMapping("/api/v1/ministries")
    @PreAuthorize("hasAuthority('ministries.read')")
    public List<OperationsService.MinistryRecord> ministries(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.ministries(principal);
    }

    @GetMapping("/api/v1/ministries/people")
    @PreAuthorize("hasAuthority('ministries.read')")
    public List<OperationsService.DirectoryPerson> ministryDirectory(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.ministryDirectory(principal);
    }

    @PostMapping("/api/v1/ministries")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ministries.write')")
    public OperationsService.MinistryRecord createMinistry(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody MinistryPayload payload, HttpServletRequest request) {
        return operationsService.createMinistry(principal,
                new OperationsService.MinistryRequest(payload.name(), payload.description(), payload.leaderPersonId(),
                        payload.ministryType(), payload.parentMinistryId()), request.getRemoteAddr());
    }

    @PutMapping("/api/v1/ministries/{id}")
    @PreAuthorize("hasAuthority('ministries.write')")
    public OperationsService.MinistryRecord updateMinistry(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @Valid @RequestBody MinistryUpdatePayload payload, HttpServletRequest request) {
        return operationsService.updateMinistry(principal, id,
                new OperationsService.MinistryUpdateRequest(payload.name(), payload.description(), payload.leaderPersonId(),
                        payload.ministryType(), payload.parentMinistryId(), payload.active()), request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/ministries/{id}")
    @PreAuthorize("hasAuthority('ministries.write')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveMinistry(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id, HttpServletRequest request) {
        operationsService.archiveMinistry(principal, id, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/ministries/{id}/members")
    @PreAuthorize("hasAuthority('ministries.read')")
    public List<OperationsService.MinistryMemberRecord> ministryMembers(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id) {
        return operationsService.ministryMembers(principal, id);
    }

    @PostMapping("/api/v1/ministries/{id}/members")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ministries.write')")
    public void addMinistryMember(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
            @Valid @RequestBody MinistryMemberPayload payload, HttpServletRequest request) {
        operationsService.addMinistryMember(principal, id,
                new OperationsService.MinistryMemberRequest(payload.personId(), payload.role(), payload.joinedAt()), request.getRemoteAddr());
    }

    @PutMapping("/api/v1/ministries/{id}/members/{personId}")
    @PreAuthorize("hasAuthority('ministries.write')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateMinistryMember(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
            @PathVariable String personId, @Valid @RequestBody MinistryMemberUpdatePayload payload, HttpServletRequest request) {
        operationsService.updateMinistryMember(principal, id, personId,
                new OperationsService.MinistryMemberRequest(personId, payload.role(), payload.joinedAt()), request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/ministries/{id}/members/{personId}")
    @PreAuthorize("hasAuthority('ministries.write')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMinistryMember(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
            @PathVariable String personId, HttpServletRequest request) {
        operationsService.removeMinistryMember(principal, id, personId, request.getRemoteAddr());
    }

    @GetMapping("/api/v1/reports/summary")
    @PreAuthorize("hasAuthority('reports.read')")
    public OperationsService.ReportSummary reportSummary(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        validatePeriod(from, to);
        return operationsService.reportSummary(principal, from, to);
    }

    @GetMapping("/api/v1/cms/pages")
    @PreAuthorize("hasAuthority('cms.read')")
    public List<OperationsService.CmsPage> cmsPages(@AuthenticationPrincipal AppPrincipal principal) {
        return operationsService.cmsPages(principal);
    }

    @PostMapping("/api/v1/cms/pages")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('cms.write')")
    public OperationsService.CmsPage createCmsPage(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody CmsPagePayload payload, HttpServletRequest request) {
        return operationsService.createCmsPage(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PutMapping("/api/v1/cms/pages/{id}")
    @PreAuthorize("hasAuthority('cms.write')")
    public OperationsService.CmsPage updateCmsPage(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
            @Valid @RequestBody CmsPagePayload payload, HttpServletRequest request) {
        return operationsService.updateCmsPage(principal, id, payload.toRequest(), request.getRemoteAddr());
    }

    @PostMapping("/api/v1/cms/pages/{id}/publish")
    @PreAuthorize("hasAuthority('cms.publish')")
    public OperationsService.CmsPage publishCmsPage(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return operationsService.publishCmsPage(principal, id, request.getRemoteAddr());
    }

    @DeleteMapping("/api/v1/cms/pages/{id}")
    @PreAuthorize("hasAuthority('cms.write')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveCmsPage(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id, HttpServletRequest request) {
        operationsService.archiveCmsPage(principal, id, request.getRemoteAddr());
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(BAD_REQUEST, "The start date must not be after the end date");
        }
    }

    public record AccountPayload(@NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9._-]+") String code,
                                 @NotBlank @Size(max = 200) String name,
                                 @NotNull OperationsService.AccountCategory category) { }

    public record SourceMappingPayload(@NotNull FinancePostingService.MappingType type,
                                       @NotBlank @Size(max = 100) String sourceKey,
                                       @NotBlank @Size(max = 36) String accountId) { }

    public record JournalLinePayload(@NotBlank String accountId, @Size(max = 500) String description,
                                     @NotNull @Digits(integer = 13, fraction = 2) BigDecimal debit,
                                     @NotNull @Digits(integer = 13, fraction = 2) BigDecimal credit) {
        private OperationsService.JournalLineRequest toRequest() {
            return new OperationsService.JournalLineRequest(accountId, description, debit, credit);
        }
    }

    public record JournalPayload(@NotNull @PastOrPresent LocalDate entryDate, @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                                 @Size(max = 80) String reference,
                                 @NotBlank @Size(max = 1000) String description,
                                 @NotNull @Size(min = 2, max = 100) List<@Valid JournalLinePayload> lines) {
        private OperationsService.JournalRequest toRequest() {
            return new OperationsService.JournalRequest(entryDate, currency, reference, description,
                    lines.stream().map(JournalLinePayload::toRequest).toList());
        }
    }

    public record ExpensePayload(@NotBlank @Size(max = 100) String category, @Size(max = 200) String vendor,
                                 @NotBlank @Size(max = 1000) String description,
                                 @NotNull @PastOrPresent LocalDate incurredOn,
                                 @NotNull @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal amount,
                                 @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                                 @Size(max = 36) String ministryId) {
        private OperationsService.ExpenseRequest toRequest() {
            return new OperationsService.ExpenseRequest(category, vendor, description, incurredOn, amount, currency, ministryId);
        }
    }

    public record ExpenseDecisionPayload(@NotBlank @Pattern(regexp = "APPROVED|REJECTED") String status,
                                         @Size(max = 500) String note,
                                         Long expectedVersion) { }

    public record ExpensePaymentPayload(@NotNull @PastOrPresent LocalDate paidOn,
                                        @NotNull ContributionMethod method,
                                        Long expectedVersion) { }

    public record PeriodClosePayload(@Size(max = 120) String label,
                                     @NotNull LocalDate periodStart,
                                     @NotNull LocalDate periodEnd,
                                     @Size(max = 500) String notes) { }

    public record BudgetPayload(@jakarta.validation.constraints.Min(2000) @jakarta.validation.constraints.Max(2100) int budgetYear,
                                @NotBlank @Pattern(regexp = "INCOME|EXPENSE") String itemType,
                                @NotBlank @Size(max = 100) String categoryOrFund,
                                @NotNull @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal annualAmount,
                                @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                                @Size(max = 500) String notes,
                                Long expectedVersion) {
        private OperationsService.BudgetRequest toRequest() {
            return new OperationsService.BudgetRequest(budgetYear, itemType, categoryOrFund, annualAmount, currency, notes, expectedVersion);
        }
    }

    public record AttendanceSessionPayload(@NotBlank @Size(max = 200) String title,
                                           @NotNull @PastOrPresent LocalDate heldOn, @Size(max = 1000) String notes,
                                           @Size(max = 36) String ministryId) { }
    public record AttendanceEntryPayload(@NotBlank String personId, @NotNull OperationsService.AttendanceStatus status) { }

    public record AssetPayload(@NotBlank @Size(max = 80) String assetTag, @NotBlank @Size(max = 200) String name,
                               @NotBlank @Size(max = 100) String category, @PastOrPresent LocalDate acquiredOn,
                               @DecimalMin("0") @Digits(integer = 13, fraction = 2) BigDecimal purchaseCost,
                               @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                               @Size(max = 200) String location, @NotNull OperationsService.AssetCondition condition,
                               @Size(max = 1000) String notes) {
        private OperationsService.AssetRequest toRequest() {
            return new OperationsService.AssetRequest(assetTag, name, category, acquiredOn, purchaseCost,
                    currency, location, condition, notes);
        }
    }

    public record AssetUpdatePayload(@NotNull OperationsService.AssetCondition condition,
                                     @Size(max = 200) String location, @NotNull Boolean active) { }

    public record MinistryPayload(@NotBlank @Size(max = 160) String name, @Size(max = 1000) String description,
                                  @Size(max = 36) String leaderPersonId, OperationsService.MinistryType ministryType,
                                  @Size(max = 36) String parentMinistryId) { }
    public record MinistryUpdatePayload(@NotBlank @Size(max = 160) String name, @Size(max = 1000) String description,
                                        @Size(max = 36) String leaderPersonId, @NotNull OperationsService.MinistryType ministryType,
                                        @Size(max = 36) String parentMinistryId, @NotNull Boolean active) { }
    public record MinistryMemberPayload(@NotBlank @Size(max = 36) String personId,
                                        @NotBlank @Size(max = 100) String role,
                                        @NotNull @PastOrPresent LocalDate joinedAt) { }
    public record MinistryMemberUpdatePayload(@NotBlank @Size(max = 100) String role,
                                              @NotNull @PastOrPresent LocalDate joinedAt) { }

    public record CmsSectionPayload(@NotNull OperationsService.CmsSectionType type, @Size(max = 200) String heading,
                                    @Size(max = 8000) String body, @Size(max = 1000) String imageUrl,
                                    @Size(max = 80) String buttonText, @Size(max = 1000) String buttonUrl) {
        private OperationsService.CmsSection toRequest() {
            return new OperationsService.CmsSection(type, heading, body, imageUrl, buttonText, buttonUrl);
        }
    }
    public record CmsDesignPayload(@NotBlank String theme, @NotBlank String heroLayout) {
        private OperationsService.CmsDesign toRequest() { return new OperationsService.CmsDesign(theme, heroLayout); }
    }
    public record CmsPagePayload(@NotBlank @Size(max = 160) String slug, @NotBlank @Size(max = 200) String title,
                                 @Size(max = 200000) String body, OperationsService.CmsPageType pageType,
                                 @Size(max = 80) String navigationLabel, @Size(max = 500) String excerpt,
                                 @Size(max = 200) String heroTitle, @Size(max = 500) String heroSubtitle,
                                 @Size(max = 1000) String heroImageUrl, @Size(max = 200) String seoTitle,
                                 @Size(max = 320) String seoDescription, boolean featured, int sortOrder,
                                 @Size(max = 24) List<@Valid CmsSectionPayload> sections, @Valid CmsDesignPayload design) {
        private OperationsService.CmsPageRequest toRequest() {
            return new OperationsService.CmsPageRequest(slug, title, body, pageType, navigationLabel, excerpt,
                    heroTitle, heroSubtitle, heroImageUrl, seoTitle, seoDescription, featured, sortOrder,
                    sections == null ? null : sections.stream().map(CmsSectionPayload::toRequest).toList(),
                    design == null ? null : design.toRequest());
        }
    }
}