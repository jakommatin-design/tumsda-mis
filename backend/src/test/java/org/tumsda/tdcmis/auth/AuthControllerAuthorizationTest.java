package org.tumsda.tdcmis.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class AuthControllerAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @Test
    void refreshEndpointAcceptsRefreshTokenWithoutExpiredAccessToken() throws Exception {
        AuthService.AuthResponse renewed = new AuthService.AuthResponse(
                "user-id", "church-id", "member", "Member", List.of(), List.of(),
                "access-jwt", "rotated-refresh", "Bearer",
                Instant.parse("2026-12-10T22:30:00Z"), Instant.parse("2027-01-09T22:00:00Z"));
        when(authService.refresh("refresh-token-with-sufficient-length-123456")).thenReturn(renewed);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType("application/json")
                        .content("""
                                {"refreshToken":"refresh-token-with-sufficient-length-123456"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.refreshToken").value("rotated-refresh"));

        verify(authService).refresh("refresh-token-with-sufficient-length-123456");
    }
}
