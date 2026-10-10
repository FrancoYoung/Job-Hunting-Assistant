package com.jobassistant.architecture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ScaffoldHttpTest {
    @Autowired MockMvc mvc;

    @Test void allFiveModulesExposeOnlyScaffoldState() throws Exception {
        String[] modules = {"account", "profile", "jobs", "resume", "ai-tools"};
        String[] owners = {"A", "B", "C", "D", "E"};
        for (int i = 0; i < modules.length; i++) {
            mvc.perform(get("/api/" + modules[i] + "/status"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.owner").value(owners[i]))
                .andExpect(jsonPath("$.data.state").value("SCAFFOLD"));
        }
    }

    @Test void healthIsLivenessNotAPersistenceClaim() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.scope").value("application-process"));
    }

    @Test void businessRoutesAreNotAccidentallyPublic() throws Exception {
        mvc.perform(get("/api/resume/private")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post("/api/resume/save")).andExpect(status().isForbidden());
    }
}
