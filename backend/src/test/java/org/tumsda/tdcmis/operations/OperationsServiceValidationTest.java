package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.members.CloudinaryPhotoService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OperationsServiceValidationTest {
    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private FinancePostingService financePostingService;
    @Mock
    private CloudinaryPhotoService photoService;

    @Test
    void journalLineCannotHaveBothDebitAndCreditOrNeither() {
        OperationsService service = new OperationsService(jdbcTemplate, financePostingService, photoService);
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "bookkeeper", "Bookkeeper", List.of());
        OperationsService.JournalRequest request = new OperationsService.JournalRequest(
                LocalDate.parse("2026-12-01"), "TZS", null, "Invalid journal", List.of(
                new OperationsService.JournalLineRequest("account-id", null, BigDecimal.ZERO, BigDecimal.ZERO),
                new OperationsService.JournalLineRequest("other-account-id", null, BigDecimal.ZERO, BigDecimal.ONE)));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.createJournal(principal, request, "127.0.0.1"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void journalRejectsUnsupportedCurrencyBeforeWriting() {
        OperationsService service = new OperationsService(jdbcTemplate, financePostingService, photoService);
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "bookkeeper", "Bookkeeper", List.of());
        OperationsService.JournalRequest request = new OperationsService.JournalRequest(
                LocalDate.parse("2026-12-01"), "usd", null, "Invalid currency", List.of(
                new OperationsService.JournalLineRequest("account-id", null, BigDecimal.ONE, BigDecimal.ZERO),
                new OperationsService.JournalLineRequest("other-account-id", null, BigDecimal.ZERO, BigDecimal.ONE)));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.createJournal(principal, request, "127.0.0.1"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void cmsSectionsTreatMissingAndJsonNullDataAsAnEmptyList() throws Exception {
        assertEquals(List.of(), OperationsService.parseCmsSections(null));
        assertEquals(List.of(), OperationsService.parseCmsSections("null"));
    }

    @Test
    void cmsDesignUsesDefaultsForMissingAndJsonNullData() throws Exception {
        assertEquals(OperationsService.CmsDesign.DEFAULT, OperationsService.parseCmsDesign(null));
        assertEquals(OperationsService.CmsDesign.DEFAULT, OperationsService.parseCmsDesign("null"));
    }
}