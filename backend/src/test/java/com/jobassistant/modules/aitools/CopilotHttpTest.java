package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.CopilotModels.Message;
import com.jobassistant.modules.aitools.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

@AiToolsHttpTest
class CopilotHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Test void historyIsAccountScopedAndClearedByConversationDeletion() throws Exception {
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        mvc.perform(get("/api/ai-tools/copilot/conversations")).andExpect(status().isUnauthorized());
        String body = mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(CopilotWorkflowTest.input()))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(body).path("data").path("id").asText();
        mvc.perform(get("/api/ai-tools/copilot/conversations").session(alice)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value(id))
            .andExpect(jsonPath("$.data[0].title").value("项目")).andExpect(jsonPath("$.data[0].resumeId").isEmpty())
            .andExpect(jsonPath("$.data[0].versionId").isEmpty()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/ai-tools/copilot/conversations").session(bob)).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(delete("/api/ai-tools/copilot/conversations/" + id).session(alice).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/ai-tools/copilot/conversations").session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }
    @Test void sameTrustedUserCanReadAcrossSessionsButAnotherAccountCannot() throws Exception {
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        var created = mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(CopilotWorkflowTest.input()))).andExpect(status().isOk()).andReturn();
        String id = mapper.readTree(created.getResponse().getContentAsString()).path("data").path("id").asText();
        String path = "/api/ai-tools/copilot/conversations/" + id;
        mvc.perform(get(path).session(AccountTestLogin.loginAgain(mvc, alice))).andExpect(status().isOk());
        mvc.perform(get(path).session(bob)).andExpect(status().isNotFound());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
    @Test void blankKeyDoesNotInventReplyAndOtherSessionsCannotReadOrMutate() throws Exception {
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        mvc.perform(get("/api/ai-tools/copilot/session").session(alice)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.configured").value(false)).andExpect(jsonPath("$.data.csrfToken").isNotEmpty())
            .andExpect(header().string("Cache-Control", "no-store"));
        String body = mapper.writeValueAsString(CopilotWorkflowTest.input());
        mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).contentType("application/json").content(body)).andExpect(status().isForbidden());
        String response = mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).path("data").path("id").asText(), root = "/api/ai-tools/copilot/conversations/" + id;
        mvc.perform(get(root).session(bob)).andExpect(status().isNotFound());
        mvc.perform(post(root + "/messages").session(bob).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(new Message("m1", "润色"))))
            .andExpect(status().isNotFound());
        mvc.perform(post(root + "/end").session(bob).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(delete(root).session(bob).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(root + "/messages").session(alice).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(new Message("m1", "润色"))))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));
        mvc.perform(get(root).session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("OPEN"))
            .andExpect(jsonPath("$.data.messages").isEmpty()).andExpect(jsonPath("$.data.result").isEmpty())
            .andExpect(jsonPath("$.data.base.revision").value("rev1"));
        mvc.perform(post(root + "/scores").session(alice).with(csrf()).contentType("application/json")
            .content("{\"requestId\":\"q1\",\"externalProcessingConsent\":true}"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"));
        mvc.perform(get(root + "/scores").session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(delete(root).session(alice).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(root).session(alice)).andExpect(status().isNotFound());
    }
    @Test void missingFormalResumeFailsExplicitlyAndMalformedContextIs400() throws Exception {
        mvc.perform(post("/api/ai-tools/copilot/conversations").session(AccountTestLogin.register(mvc)).with(csrf()).contentType("application/json")
            .content("{\"resumeId\":\"r1\",\"versionId\":\"v1\",\"externalProcessingConsent\":true}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESUME_NOT_FOUND"));
        mvc.perform(post("/api/ai-tools/copilot/conversations").session(AccountTestLogin.register(mvc)).with(csrf()).contentType("application/json").content("{broken"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTEXT"));
    }
}
