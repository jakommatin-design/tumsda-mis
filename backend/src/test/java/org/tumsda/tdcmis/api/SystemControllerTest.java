package org.tumsda.tdcmis.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.tumsda.tdcmis.config.SecurityConfiguration;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SystemController.class)
@Import(SecurityConfiguration.class)
class SystemControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthReportsApiAvailabilityWithoutClaimingDatabaseIsConfigured() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.service", is("tumsda-mis-api")))
                .andExpect(jsonPath("$.databaseStatus", is("NOT_CONFIGURED")));
    }
}