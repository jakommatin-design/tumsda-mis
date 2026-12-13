package org.tumsda.tdcmis.audit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest(AuditController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class AuditAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditService auditService;

    @Test
    void auditReaderCanQueryOnlyTheBoundedPageRequested() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "auditor", "Auditor", List.of());
        when(auditService.search(principal, "USER_LOGIN", "USER", null, 30))
                .thenReturn(new AuditService.AuditPage(List.of(), null));

        mockMvc.perform(get("/api/v1/audit")
                        .param("action", "USER_LOGIN")
                        .param("entityType", "USER")
                        .param("limit", "30")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("audit.read"))))))
                .andExpect(status().isOk());

        verify(auditService).search(principal, "USER_LOGIN", "USER", null, 30);
    }

    @Test
    void accountWithoutAuditPermissionCannotReadAuditEvents() throws Exception {
        mockMvc.perform(get("/api/v1/audit")
                        .with(user("member").authorities(new SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(auditService);
    }

    @Test
    void oversizedPageIsRejectedBeforeQuerying() throws Exception {
        mockMvc.perform(get("/api/v1/audit")
                        .param("limit", "101")
                        .with(user("auditor").authorities(new SimpleGrantedAuthority("audit.read"))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(auditService);
    }

    @Test
    void onlyChurchAdministratorsCanClearAuditHistory() throws Exception {
        mockMvc.perform(delete("/api/v1/audit")
                        .with(user("auditor").authorities(new SimpleGrantedAuthority("audit.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(auditService);
    }

    @Test
    void administratorCanClearHistoryAndReceivesDeletedCount() throws Exception {
        AppPrincipal principal = new AppPrincipal("admin-id", "church-id", "admin", "Administrator", List.of());
        when(auditService.clear(eq(principal), anyString())).thenReturn(new AuditService.ClearResult(12));

        mockMvc.perform(delete("/api/v1/audit")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("users.manage"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedCount").value(12));

        verify(auditService).clear(eq(principal), anyString());
    }
}