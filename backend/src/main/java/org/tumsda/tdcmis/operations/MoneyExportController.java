package org.tumsda.tdcmis.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.time.LocalDate;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MoneyExportController {
    private static final MediaType XLSX_TYPE =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final MoneyDocumentService moneyDocumentService;

    public MoneyExportController(MoneyDocumentService moneyDocumentService) {
        this.moneyDocumentService = moneyDocumentService;
    }

    @GetMapping("/contributions/{id}/receipt.pdf")
    @PreAuthorize("hasAuthority('giving.read')")
    public ResponseEntity<byte[]> receiptPdf(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id) {
        byte[] pdf = moneyDocumentService.receiptPdf(principal, id);
        return pdfResponse(pdf, "receipt-" + id.substring(0, Math.min(8, id.length())) + ".pdf");
    }

    @GetMapping("/contributions/statement.pdf")
    @PreAuthorize("hasAnyAuthority('giving.read', 'reports.read')")
    public ResponseEntity<byte[]> statementPdf(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) String memberId,
            @RequestParam(required = false) String donorName) {
        byte[] pdf = moneyDocumentService.annualStatementPdf(principal, year, memberId, donorName);
        return pdfResponse(pdf, "annual-giving-statement-" + year + ".pdf");
    }

    @GetMapping("/reports/preview")
    @PreAuthorize("hasAuthority('reports.read')")
    public MoneyDocumentService.ReportDocument preview(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "MONTHLY_BOARD_PACK") MoneyDocumentService.ReportTemplate template,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return moneyDocumentService.buildReport(principal, template, from, to);
    }

    @GetMapping("/reports/export.pdf")
    @PreAuthorize("hasAuthority('reports.read')")
    public ResponseEntity<byte[]> exportPdf(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "MONTHLY_BOARD_PACK") MoneyDocumentService.ReportTemplate template,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        byte[] pdf = moneyDocumentService.reportPdf(principal, template, from, to);
        return pdfResponse(pdf, "tumsda-" + template.name().toLowerCase(Locale.ROOT) + ".pdf");
    }

    @GetMapping("/reports/export.xlsx")
    @PreAuthorize("hasAuthority('reports.read')")
    public ResponseEntity<byte[]> exportExcel(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(defaultValue = "MONTHLY_BOARD_PACK") MoneyDocumentService.ReportTemplate template,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        byte[] bytes = moneyDocumentService.reportExcel(principal, template, from, to);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("tumsda-" + template.name().toLowerCase(Locale.ROOT) + ".xlsx")
                .build());
        return ResponseEntity.ok().headers(headers).contentType(XLSX_TYPE).body(bytes);
    }

    private ResponseEntity<byte[]> pdfResponse(byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.inline().filename(filename).build());
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_PDF).body(bytes);
    }
}
