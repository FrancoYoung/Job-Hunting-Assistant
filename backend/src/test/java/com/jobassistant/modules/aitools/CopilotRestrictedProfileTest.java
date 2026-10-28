package com.jobassistant.modules.aitools;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("local")
class CopilotRestrictedProfileTest {
    @Autowired MockMvc mvc;
    @Test void upstreamAccountBoundaryRejectsAnonymousEvenInLocalMode() throws Exception {
        mvc.perform(get("/api/ai-tools/copilot/session")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/ai-tools/copilot/conversations")).andExpect(status().isForbidden());
    }
}
