package org.tumsda.tdcmis.giving;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ContributionController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class ContributionAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ContributionService contributionService;

    @Test
    void givingReaderCanSearchChurchScopedEntriesAndSummary() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "reader", "Reader", List.of());
        when(contributionService.search(principal, null, null, null, 50))
                .thenReturn(new ContributionService.ContributionPage(List.of(), null));
        when(contributionService.summarize(principal, null, null)).thenReturn(List.of());
        var auth = authenticated(principal, null, List.of(new SimpleGrantedAuthority("giving.read")));

        mockMvc.perform(get("/api/v1/contributions").with(authentication(auth)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/contributions/summary").with(authentication(auth)))
                .andExpect(status().isOk());

        verify(contributionService).search(principal, null, null, null, 50);
        verify(contributionService).summarize(principal, null, null);
    }

    @Test
    void accountWithoutGivingReadCannotReadEntries() throws Exception {
        mockMvc.perform(get("/api/v1/contributions")
                        .with(user("member").authorities(new SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(contributionService);
    }

    @Test
    void givingWriterCanRecordAReceiptWithExactDecimalAmount() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "clerk", "Clerk", List.of());
        ContributionService.ContributionRecord created = new ContributionService.ContributionRecord(
                "record-id", "Donor", "General", LocalDate.parse("2026-12-10"), "125.40", "TZS", "CASH",
                null, null, "RECEIPT", null, null, false, Instant.parse("2026-12-10T12:00:00Z"));
        when(contributionService.create(eq(principal), any(ContributionService.CreateContributionRequest.class), any()))
                .thenReturn(created);

        mockMvc.perform(post("/api/v1/contributions")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("giving.write")))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"donorName":"Donor","fund":"General","receivedOn":"2026-12-10",
                                 "amount":125.40,"currency":"TZS","method":"CASH"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value("125.40"))
                .andExpect(jsonPath("$.entryType").value("RECEIPT"));

        verify(contributionService).create(eq(principal), any(ContributionService.CreateContributionRequest.class), any());
    }

    @Test
    void invalidAmountIsRejectedBeforeServiceCall() throws Exception {
        mockMvc.perform(post("/api/v1/contributions")
                        .with(user("clerk").authorities(new SimpleGrantedAuthority("giving.write")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fund":"General","receivedOn":"2026-12-10","amount":0.001,
                                 "currency":"TZS","method":"CASH"}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(contributionService);
    }

    @Test
    void givingWriterCannotReverseWithoutSeparateReversePermission() throws Exception {
        mockMvc.perform(post("/api/v1/contributions/record-id/reverse")
                        .with(user("clerk").authorities(new SimpleGrantedAuthority("giving.write")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Correction\",\"reversalDate\":\"2026-12-10\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(contributionService);
    }
}