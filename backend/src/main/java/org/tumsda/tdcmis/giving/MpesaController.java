package org.tumsda.tdcmis.giving;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/mpesa")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MpesaController {
    private final MpesaImportService mpesaImportService;

    public MpesaController(MpesaImportService mpesaImportService) {
        this.mpesaImportService = mpesaImportService;
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('giving.write')")
    public MpesaImportService.MpesaImportResponse importStatement(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) {
        return mpesaImportService.importCsv(principal, file, request.getRemoteAddr());
    }

    @GetMapping("/lines")
    @PreAuthorize("hasAuthority('giving.read')")
    public List<MpesaImportService.MpesaLineRecord> lines(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "ALL") String status) {
        return mpesaImportService.listLines(principal, status);
    }

    @PostMapping("/lines/{id}/match")
    @PreAuthorize("hasAuthority('giving.write')")
    public MpesaImportService.MpesaLineRecord matchLine(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody MatchPayload payload,
            HttpServletRequest request) {
        return mpesaImportService.matchLine(principal, id,
                new MpesaImportService.MatchLineRequest(
                        payload.contributionId(), payload.fund(), payload.memberId(), payload.donorName(), payload.notes()),
                request.getRemoteAddr());
    }

    @PostMapping("/lines/{id}/ignore")
    @PreAuthorize("hasAuthority('giving.write')")
    public MpesaImportService.MpesaLineRecord ignoreLine(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            HttpServletRequest request) {
        return mpesaImportService.ignoreLine(principal, id, request.getRemoteAddr());
    }

    public record MatchPayload(
            @Size(max = 36) String contributionId,
            @Size(max = 100) String fund,
            @Size(max = 36) String memberId,
            @Size(max = 200) String donorName,
            @Size(max = 1000) String notes
    ) { }
}
