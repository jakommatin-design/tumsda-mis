package org.tumsda.tdcmis.operations;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.time.LocalDate;
import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/org")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MinistryStructureController {
    private final MinistryStructureService service;

    public MinistryStructureController(MinistryStructureService service) {
        this.service = service;
    }

    @GetMapping("/tree")
    @PreAuthorize("hasAuthority('ministries.read')")
    public MinistryStructureService.OrgTreeResponse tree(@AuthenticationPrincipal AppPrincipal principal) {
        return service.tree(principal);
    }

    @PostMapping("/units")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.OrgUnitView createUnit(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody UnitPayload payload,
            HttpServletRequest request) {
        return service.createUnit(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PutMapping("/units/{id}")
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.OrgUnitView updateUnit(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody UnitPayload payload,
            HttpServletRequest request) {
        return service.updateUnit(principal, id, payload.toRequest(), request.getRemoteAddr());
    }

    @DeleteMapping("/units/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('ministries.write')")
    public void archiveUnit(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            HttpServletRequest request) {
        service.archiveUnit(principal, id, request.getRemoteAddr());
    }

    @PostMapping("/positions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.OrgPositionView createPosition(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody PositionPayload payload,
            HttpServletRequest request) {
        return service.createPosition(principal,
                new MinistryStructureService.PositionRequest(
                        payload.orgUnitId(),
                        payload.title(),
                        Boolean.TRUE.equals(payload.isLeader()),
                        payload.nominatingRequired() == null || payload.nominatingRequired(),
                        payload.termMonths() == null ? 12 : payload.termMonths()),
                request.getRemoteAddr());
    }

    @PostMapping("/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.AssignmentCreationResult createAssignment(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody AssignmentPayload payload,
            HttpServletRequest request) {
        return service.createAssignment(principal,
                new MinistryStructureService.AssignmentRequest(
                        payload.positionId(),
                        payload.personId(),
                        payload.termStart(),
                        payload.termEnd(),
                        Boolean.TRUE.equals(payload.nominated())),
                request.getRemoteAddr());
    }

    @PostMapping("/assignments/{id}/approve-nomination")
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.OrgAssignmentView approveNomination(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            HttpServletRequest request) {
        return service.approveNomination(principal, id, request.getRemoteAddr());
    }

    @PostMapping("/assignments/{id}/handover")
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.HandoverResult handover(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody HandoverPayload payload,
            HttpServletRequest request) {
        return service.handoverAssignment(principal, id,
                new MinistryStructureService.HandoverRequest(
                        payload.handoverNotes(),
                        payload.successorPersonId(),
                        payload.successorTermStart(),
                        payload.successorTermEnd()),
                request.getRemoteAddr());
    }

    @PostMapping("/template")
    @PreAuthorize("hasAuthority('ministries.write')")
    public MinistryStructureService.StarterTemplateResult applyTemplate(
            @AuthenticationPrincipal AppPrincipal principal,
            HttpServletRequest request) {
        return service.applySdaStarterTemplate(principal, request.getRemoteAddr());
    }

    @GetMapping("/people/{personId}/roles")
    @PreAuthorize("hasAnyAuthority('members.read', 'ministries.read')")
    public List<MinistryStructureService.MemberRoleSummary> personRoles(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String personId) {
        return service.personRoles(principal, personId);
    }

    public record UnitPayload(
            @NotBlank @Size(max = 160) String name,
            @NotNull MinistryStructureService.UnitType unitType,
            @Size(max = 36) String parentId,
            @Size(max = 1000) String description,
            @Size(max = 24) String colorToken) {
        private MinistryStructureService.UnitRequest toRequest() {
            return new MinistryStructureService.UnitRequest(name, unitType, parentId, description, colorToken);
        }
    }

    public record PositionPayload(
            @NotBlank @Size(max = 36) String orgUnitId,
            @NotBlank @Size(max = 120) String title,
            Boolean isLeader,
            Boolean nominatingRequired,
            @Min(1) @Max(120) Integer termMonths) {
    }

    public record AssignmentPayload(
            @NotBlank @Size(max = 36) String positionId,
            @NotBlank @Size(max = 36) String personId,
            @NotNull LocalDate termStart,
            LocalDate termEnd,
            Boolean nominated) {
    }

    public record HandoverPayload(
            @Size(max = 1000) String handoverNotes,
            @Size(max = 36) String successorPersonId,
            LocalDate successorTermStart,
            LocalDate successorTermEnd) {
    }
}
