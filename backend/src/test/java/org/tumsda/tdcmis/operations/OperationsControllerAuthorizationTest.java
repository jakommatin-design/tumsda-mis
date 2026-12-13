package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OperationsController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class OperationsControllerAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OperationsService operationsService;

    @Test
    void financeEndpointRequiresFinanceReadPermission() throws Exception {
        mockMvc.perform(get("/api/v1/finance/accounts")
                        .with(user("member").authorities(new SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(operationsService);
    }

    @Test
    void financeReaderCanListChurchAccounts() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "bookkeeper", "Bookkeeper", List.of());
        when(operationsService.accounts(principal)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/finance/accounts")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("finance.read"))))))
                .andExpect(status().isOk());

        verify(operationsService).accounts(principal);
    }

    @Test
    void expenseWriterCanSubmitAValidatedClaim() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "clerk", "Clerk", List.of());
        OperationsService.ExpenseRecord record = new OperationsService.ExpenseRecord(
                "expense-id", "Utilities", "Vendor", "Power bill", LocalDate.parse("2026-12-01"),
                "125.50", "TZS", "PENDING", null, null, null, Instant.parse("2026-12-10T12:00:00Z"));
        when(operationsService.createExpense(eq(principal), any(OperationsService.ExpenseRequest.class), any())).thenReturn(record);

        mockMvc.perform(post("/api/v1/expenses")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("expenses.write")))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"Utilities","vendor":"Vendor","description":"Power bill",
                                 "incurredOn":"2026-12-01","amount":125.50,"currency":"TZS"}
                                """))
                .andExpect(status().isCreated());

        verify(operationsService).createExpense(eq(principal), any(OperationsService.ExpenseRequest.class), any());
    }

    @Test
    void financeWriterCanConfigureAChurchSourceMapping() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "treasurer", "Treasurer", List.of());
        FinancePostingService.SourceAccountMapping mapping = new FinancePostingService.SourceAccountMapping(
                "mapping-id", FinancePostingService.MappingType.FUND_CREDIT, "General", "account-id",
                "4000", "General Giving", "INCOME");
        when(operationsService.setSourceMapping(eq(principal), any(FinancePostingService.MappingRequest.class), any()))
                .thenReturn(mapping);

        mockMvc.perform(put("/api/v1/finance/source-mappings")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("finance.write")))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"FUND_CREDIT","sourceKey":"General","accountId":"account-id"}
                                """))
                .andExpect(status().isOk());

        verify(operationsService).setSourceMapping(eq(principal), any(FinancePostingService.MappingRequest.class), any());
    }

    @Test
    void expensePaymentRequiresPaymentPermissionRatherThanApprovalPermission() throws Exception {
        mockMvc.perform(post("/api/v1/expenses/expense-id/pay")
                        .with(user("approver").authorities(new SimpleGrantedAuthority("expenses.approve")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"paidOn":"2026-12-10","method":"CASH"}
                                """))
                .andExpect(status().isForbidden());

        verifyNoInteractions(operationsService);
    }

    @Test
    void expensePaymentConflictIsNotConvertedToUnauthorized() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "treasurer", "Treasurer", List.of());
        when(operationsService.payExpense(eq(principal), eq("paid-id"), any(OperationsService.ExpensePayment.class), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Expense is already paid"));

        mockMvc.perform(post("/api/v1/expenses/paid-id/pay")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("expenses.pay")))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"paidOn":"2026-12-10","method":"CASH"}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidReportPeriodReturnsBadRequest() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "analyst", "Analyst", List.of());

        mockMvc.perform(get("/api/v1/reports/summary")
                        .param("from", "2026-12-10")
                        .param("to", "2026-01-01")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("reports.read"))))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(operationsService);
    }

    @Test
    void cmsWritePermissionDoesNotGrantPublishing() throws Exception {
        mockMvc.perform(post("/api/v1/cms/pages/page-id/publish")
                        .with(user("editor").authorities(new SimpleGrantedAuthority("cms.write"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(operationsService);
    }

    @Test
    void cmsReaderCannotArchivePages() throws Exception {
        mockMvc.perform(delete("/api/v1/cms/pages/page-id")
                        .with(user("editor").authorities(new SimpleGrantedAuthority("cms.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(operationsService);
    }

    @Test
    void ministryReaderCannotEditTeamRoles() throws Exception {
        mockMvc.perform(put("/api/v1/ministries/ministry-id/members/person-id")
                        .with(user("reader").authorities(new SimpleGrantedAuthority("ministries.read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"role":"Chairperson","joinedAt":"2026-01-01"}
                                """))
                .andExpect(status().isForbidden());

        verifyNoInteractions(operationsService);
    }
}