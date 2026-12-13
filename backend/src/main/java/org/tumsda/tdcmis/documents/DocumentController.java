package org.tumsda.tdcmis.documents;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.springframework.http.HttpStatus.CREATED;

@RestController
@Validated
@RequestMapping("/api/v1/documents")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class DocumentController {
    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('documents.read')")
    public List<DocumentService.DocumentRecord> list(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @Size(max = 36) String memberId,
            @RequestParam(required = false) @Size(max = 36) String ministryId) {
        return documentService.list(principal, memberId, ministryId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(CREATED)
    @PreAuthorize("hasAuthority('documents.write')")
    public DocumentService.DocumentRecord upload(@AuthenticationPrincipal AppPrincipal principal,
            @RequestParam @NotBlank @Size(max = 200) String title,
            @RequestParam @NotBlank @Size(max = 100) String category,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) @Size(max = 36) String memberId,
            @RequestParam(required = false) @Size(max = 36) String ministryId,
            HttpServletRequest request) {
        return documentService.upload(principal, title, category, file, memberId, ministryId, request.getRemoteAddr());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('documents.write')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id, HttpServletRequest request) {
        documentService.archive(principal, id, request.getRemoteAddr());
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("hasAuthority('documents.read')")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal AppPrincipal principal, @PathVariable String id,
                                             HttpServletRequest request) {
        DocumentService.DownloadedDocument download = documentService.download(principal, id, request.getRemoteAddr());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.document().contentType()))
                .contentLength(download.document().fileSize())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.document().filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(download.path()));
    }
}