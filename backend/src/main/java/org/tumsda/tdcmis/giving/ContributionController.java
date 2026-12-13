package org.tumsda.tdcmis.giving;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@Validated
@RequestMapping("/api/v1/contributions")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class ContributionController {
    private final ContributionService contributionService;

    public ContributionController(ContributionService contributionService) {
        this.contributionService = contributionService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('giving.read')")
    public ContributionService.ContributionPage search(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @Positive Long beforeId,
            @RequestParam(defaultValue = "50") int limit) {
        validatePeriod(from, to);
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Limit must be between 1 and 100");
        }
        return contributionService.search(principal, from, to, beforeId, limit);
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('giving.read')")
    public List<ContributionService.ContributionSummary> summary(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        validatePeriod(from, to);
        return contributionService.summarize(principal, from, to);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('giving.write')")
    public ContributionService.ContributionRecord create(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ContributionPayload payload,
            @org.springframework.web.bind.annotation.RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            HttpServletRequest request) {
        return contributionService.create(principal, payload.toRequest(headerKey), request.getRemoteAddr());
    }

    @PostMapping("/batch")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('giving.write')")
    public List<ContributionService.ContributionRecord> createBatch(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody List<@Valid ContributionPayload> payloads,
            HttpServletRequest request) {
        return contributionService.createBatch(
                principal,
                payloads.stream().map(p -> p.toRequest(null)).toList(),
                request.getRemoteAddr());
    }

    @GetMapping("/check-reference")
    @PreAuthorize("hasAnyAuthority('giving.read', 'giving.write')")
    public ContributionService.ReferenceCheckResult checkReference(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam ContributionMethod method,
            @RequestParam(defaultValue = "") String reference) {
        return contributionService.checkReference(principal, method, reference);
    }

    @GetMapping("/statement")
    @PreAuthorize("hasAnyAuthority('giving.read', 'reports.read')")
    public ContributionService.AnnualStatementResponse statement(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) String memberId,
            @RequestParam(required = false) String donorName) {
        return contributionService.memberStatement(principal, year, memberId, donorName);
    }

    @PostMapping("/{id}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('giving.reverse')")
    public ContributionService.ContributionRecord reverse(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody ReversalPayload payload,
            HttpServletRequest request) {
        return contributionService.reverse(principal, id, payload.reason(), payload.reversalDate(), request.getRemoteAddr());
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(BAD_REQUEST, "The start date must not be after the end date");
        }
    }

    public record ContributionPayload(
            @Size(max = 200) String donorName,
            @NotBlank @Size(max = 100) String fund,
            @NotNull @PastOrPresent LocalDate receivedOn,
            @NotNull @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal amount,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotNull ContributionMethod method,
            @Size(max = 80) String reference,
            @Size(max = 1000) String notes,
            @Size(max = 36) String memberId,
            @Size(max = 80) String idempotencyKey,
            @Size(max = 36) String ministryId) {
        private ContributionService.CreateContributionRequest toRequest(String headerKey) {
            String effectiveKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey : headerKey;
            return new ContributionService.CreateContributionRequest(
                    donorName, fund, receivedOn, amount, currency, method, reference, notes, memberId, effectiveKey, ministryId);
        }
    }

    public record ReversalPayload(
            @NotBlank @Size(max = 500) String reason,
            @NotNull @PastOrPresent LocalDate reversalDate) {
    }
}