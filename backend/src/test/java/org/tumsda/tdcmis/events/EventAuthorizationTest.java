package org.tumsda.tdcmis.events;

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
import java.time.LocalDateTime;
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

@WebMvcTest(EventController.class)
@AutoConfigureMockMvc
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "tumsda.database.enabled=true")
class EventAuthorizationTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventService eventService;

    @Test
    void eventReaderCanQueryEventsWithAChurchScopedPrincipal() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "reader", "Reader", List.of());
        when(eventService.search(principal, null, null, null, null, null, 50))
                .thenReturn(new EventService.EventPage(List.of(), null, null));

        mockMvc.perform(get("/api/v1/events")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("events.read"))))))
                .andExpect(status().isOk());

        verify(eventService).search(principal, null, null, null, null, null, 50);
    }

    @Test
    void accountWithoutEventReadCannotListEvents() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .with(user("member").authorities(new SimpleGrantedAuthority("members.read"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(eventService);
    }

    @Test
    void eventWriterCanCreateAScheduledEvent() throws Exception {
        AppPrincipal principal = new AppPrincipal("user-id", "church-id", "secretary", "Secretary", List.of());
        EventService.EventRecord event = new EventService.EventRecord(
                "event-id", "Youth meeting", null, "Meeting", LocalDateTime.parse("2026-12-20T14:00:00"),
                LocalDateTime.parse("2026-12-20T15:00:00"), "Hall", EventStatus.SCHEDULED,
                Instant.parse("2026-12-10T12:00:00Z"), Instant.parse("2026-12-10T12:00:00Z"));
        when(eventService.create(eq(principal), any(EventService.EventRequest.class), any())).thenReturn(event);

        mockMvc.perform(post("/api/v1/events")
                        .with(authentication(authenticated(principal, null, List.of(
                                new SimpleGrantedAuthority("events.write")))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Youth meeting","category":"Meeting","startsAt":"2026-12-20T14:00:00",
                                 "endsAt":"2026-12-20T15:00:00","venue":"Hall"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        verify(eventService).create(eq(principal), any(EventService.EventRequest.class), any());
    }

    @Test
    void eventEndingBeforeItStartsIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/events")
                        .with(user("secretary").authorities(new SimpleGrantedAuthority("events.write")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Invalid meeting","startsAt":"2026-12-20T15:00:00",
                                 "endsAt":"2026-12-20T14:00:00"}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(eventService);
    }
}