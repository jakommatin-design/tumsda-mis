package org.tumsda.tdcmis.members;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated;

@WebMvcTest(MemberController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class MemberAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private MemberImportService memberImportService;

    @Test
    void readPermissionUsesAuthenticatedChurchScopedPrincipal() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "reader", "Reader", List.of());
        when(memberService.search(principal, null, 50)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/members")
                        .with(authentication(authenticated(principal, null, List.of(
                                new org.springframework.security.core.authority.SimpleGrantedAuthority("members.read"))))))
                .andExpect(status().isOk());

        verify(memberService).search(eq(principal), isNull(), eq(50));
    }

    @Test
    void readOnlyAccountCannotCreateMember() throws Exception {
        mockMvc.perform(post("/api/v1/members")
                        .with(user("reader").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("members.read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Test\",\"lastName\":\"Member\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(memberService);
    }

    @Test
    void writeOnlyAccountCannotReadMembers() throws Exception {
        mockMvc.perform(get("/api/v1/members")
                        .with(user("writer").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("members.write"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(memberService);
    }

    @Test
    void readOnlyAccountCannotUploadMemberPhoto() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "profile.png", "image/png", new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/v1/members/person-id/photo").file(file)
                        .with(user("reader").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(memberService);
    }

    @Test
    void readOnlyAccountCannotImportOrUndoMembers() throws Exception {
        mockMvc.perform(post("/api/v1/members/import")
                        .with(user("reader").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("members.read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"test.csv\",\"columnMapping\":{},\"rows\":[]}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/members/import/batch-1/undo")
                        .with(user("reader").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(memberImportService);
    }
}