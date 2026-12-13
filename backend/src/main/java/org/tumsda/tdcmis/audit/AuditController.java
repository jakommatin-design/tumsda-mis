package org.tumsda.tdcmis.audit;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.time.LocalDate;

@RestController
@Validated
@RequestMapping("/api/v1/audit")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class AuditController {
    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('audit.read')")
    public AuditService.AuditPage search(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @Size(max = 100) String action,
            @RequestParam(required = false) @Size(max = 100) String entityType,
            @RequestParam(required = false) @Size(max = 120) String actor,
            @RequestParam(required = false) @Size(max = 80) String entityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @Positive Long beforeId,
            @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be between 1 and 100");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date cannot be after end date");
        }
        if (actor == null && entityId == null && from == null && to == null) {
            return auditService.search(principal, action, entityType, beforeId, limit);
        }
        return auditService.search(principal, action, entityType, actor, entityId, from, to, beforeId, limit);
    }

    @DeleteMapping
    @PreAuthorize("hasAuthority('users.manage')")
    public AuditService.ClearResult clear(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestBody(required = false) ClearAuditPayload payload,
            HttpServletRequest request) {
        if (payload == null || payload.reason() == null || payload.reason().isBlank()) {
            return auditService.clear(principal, request.getRemoteAddr());
        }
        return auditService.clear(principal, payload.reason(), request.getRemoteAddr());
    }

    public record ClearAuditPayload(@Size(max = 500) String reason) { }
}