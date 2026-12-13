package org.tumsda.tdcmis.members;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@Validated
@RequestMapping("/api/v1/members")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MemberController {
    private final MemberService memberService;
    private final MemberImportService memberImportService;

    public MemberController(MemberService memberService, MemberImportService memberImportService) {
        this.memberService = memberService;
        this.memberImportService = memberImportService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('members.read')")
    public List<MemberService.MemberResponse> search(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > 100) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be between 1 and 100");
        }
        return memberService.search(principal, search, limit);
    }

    @GetMapping("/page")
    @PreAuthorize("hasAuthority('members.read')")
    public MemberService.MemberPage searchPage(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit) {
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination parameters");
        }
        return memberService.searchPage(principal, search, offset, limit);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('members.read')")
    public MemberService.MemberResponse get(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id) {
        return memberService.get(principal, id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('members.write')")
    public MemberService.MemberResponse create(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody MemberPayload payload,
            HttpServletRequest request) {
        return memberService.create(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('members.write')")
    public MemberService.MemberResponse update(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody MemberPayload payload,
            HttpServletRequest request) {
        return memberService.update(principal, id, payload.toRequest(), request.getRemoteAddr());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('members.write')")
    public void archive(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            HttpServletRequest request) {
        memberService.archive(principal, id, request.getRemoteAddr());
    }

    @PostMapping(value = "/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('members.write')")
    public MemberService.MemberResponse uploadPhoto(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return memberService.uploadPhoto(principal, id, file, request.getRemoteAddr());
    }

    @DeleteMapping("/{id}/photo")
    @PreAuthorize("hasAuthority('members.write')")
    public MemberService.MemberResponse removePhoto(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return memberService.removePhoto(principal, id, request.getRemoteAddr());
    }

    @PostMapping("/{id}/reveal")
    @PreAuthorize("hasAuthority('members.read')")
    public MemberService.RevealedMemberContact revealContact(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return memberService.revealContact(principal, id, request.getRemoteAddr());
    }

    @PostMapping(value = "/import/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('members.write')")
    public MemberImportService.ParsedSheetResponse parseImport(@RequestParam("file") MultipartFile file) {
        return memberImportService.parseSpreadsheet(file);
    }

    @PostMapping("/import/preview")
    @PreAuthorize("hasAuthority('members.write')")
    public MemberImportService.ImportPreviewResponse previewImport(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ImportPreviewPayload payload) {
        return memberImportService.preview(principal, payload.columnMapping(), payload.rows());
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('members.write')")
    public MemberImportService.ImportCommitResponse commitImport(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ImportCommitPayload payload,
            HttpServletRequest request) {
        return memberImportService.commit(
                principal,
                payload.filename(),
                payload.skipDuplicates() == null || payload.skipDuplicates(),
                payload.columnMapping(),
                payload.rows(),
                request.getRemoteAddr());
    }

    @GetMapping("/import/batches")
    @PreAuthorize("hasAuthority('members.read')")
    public List<MemberImportService.ImportBatchSummary> importBatches(
            @AuthenticationPrincipal AppPrincipal principal) {
        return memberImportService.recentBatches(principal);
    }

    @PostMapping("/import/{batchId}/undo")
    @PreAuthorize("hasAuthority('members.write')")
    public MemberImportService.UndoBatchResponse undoImportBatch(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String batchId,
            HttpServletRequest request) {
        return memberImportService.undoBatch(principal, batchId, request.getRemoteAddr());
    }

    public record ImportPreviewPayload(
            Map<String, Integer> columnMapping,
            @jakarta.validation.constraints.NotNull List<List<String>> rows) {
    }

    public record ImportCommitPayload(
            @Size(max = 255) String filename,
            Boolean skipDuplicates,
            Map<String, Integer> columnMapping,
            @jakarta.validation.constraints.NotNull List<List<String>> rows) {
    }

    public record MemberPayload(
            @NotBlank @Size(max = 100) String firstName,
            @Size(max = 100) String middleName,
            @NotBlank @Size(max = 100) String lastName,
            @Size(max = 100) String preferredName,
            @Size(max = 50) String phone,
            @Email @Size(max = 255) String email,
            @Size(max = 1000) String address,
            @Size(max = 80) String membershipNumber,
            LocalDate membershipDate,
            MemberService.BaptismStatus baptismStatus,
            @PastOrPresent LocalDate baptismDate,
            Long expectedVersion,
            LocalDate graduationDate,
            @PastOrPresent LocalDate birthDate) {
        private MemberService.MemberWriteRequest toRequest() {
            return new MemberService.MemberWriteRequest(firstName, middleName, lastName, preferredName,
                    phone, email, address, membershipNumber, membershipDate, baptismStatus, baptismDate,
                    expectedVersion, graduationDate, birthDate);
        }
    }
}