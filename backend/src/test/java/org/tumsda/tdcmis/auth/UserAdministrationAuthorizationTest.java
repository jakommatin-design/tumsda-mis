package org.tumsda.tdcmis.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserAdministrationController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class UserAdministrationAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserAdministrationService userService;

    @Test
    void memberReaderCannotManageUsers() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users")
                        .with(user("reader").authorities(new SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService);
    }

    @Test
    void userManagerCanListAccounts() throws Exception {
        AppPrincipal principal = new AppPrincipal("admin-id", "church-id", "admin", "Admin", List.of());
        when(userService.list(principal)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/admin/users")
                        .with(authentication(authenticated(principal, null,
                                List.of(new SimpleGrantedAuthority("users.manage"))))))
                .andExpect(status().isOk());

        verify(userService).list(principal);
    }
}