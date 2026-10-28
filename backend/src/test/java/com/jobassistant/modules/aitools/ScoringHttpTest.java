package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.DeepSeekClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP workflow with explicit provider fixtures; never enabled as an application fallback. */
@AiToolsHttpTest
class ScoringHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean DeepSeekClient ai;
    @Test void scoresAndSuggestionsAreScopedAndHandoffStillRequiresCandidateValidation() throws Exception {
        when(ai.configured()).thenReturn(true); when(ai.model()).thenReturn("deepseek-flash");
        var counter = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> {
            int step = counter.getAndIncrement();
            if (step == 0) return mapper.valueToTree(ScoringServiceTest.fixture(java.util.List.of()));
            if (step == 1) return mapper.readTree("{\"requirements\":[\"精简职责描述\"],\"conflicts\":[],\"edits\":[{\"sectionId\":\"s1\",\"content\":\"承担前端页面开发工作。\",\"factIds\":[\"f1\"],\"reason\":\"精简表达\"}]}");
            return mapper.readTree("{\"checks\":[{\"sectionId\":\"s1\",\"status\":\"SUPPORTED\",\"reason\":\"与原文一致\",\"evidence\":[{\"factId\":\"f1\",\"quote\":\"负责前端页面开发。\"}]}]}");
        }).when(ai).complete(anyList());
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        String response = mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(CopilotWorkflowTest.input())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).path("data").path("id").asText();
        String root = "/api/ai-tools/copilot/conversations/" + id;
        String request = "{\"requestId\":\"q1\",\"externalProcessingConsent\":true}";
        mvc.perform(post(root + "/scores").session(alice).contentType("application/json").content(request)).andExpect(status().isForbidden());
        mvc.perform(post(root + "/scores").session(bob).with(csrf()).contentType("application/json").content(request)).andExpect(status().isNotFound());
        response = mvc.perform(post(root + "/scores").session(alice).with(csrf()).contentType("application/json").content(request))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.overall").value(61))
            .andExpect(jsonPath("$.data.targetStatus").value("NO_TARGET"))
            .andExpect(jsonPath("$.data.baseRevision").value("rev1")).andReturn().getResponse().getContentAsString();
        String scoreId = mapper.readTree(response).path("data").path("id").asText();
        String score = "/api/ai-tools/copilot/scores/" + scoreId;
        mvc.perform(get(score).session(bob)).andExpect(status().isNotFound());
        mvc.perform(get(root + "/scores").session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(post(score + "/suggestions/s1/conversation").session(bob).with(csrf()).contentType("application/json").content("{\"requestId\":\"h1\"}")).andExpect(status().isNotFound());
        response = mvc.perform(post(score + "/suggestions/s1/conversation").session(alice).with(csrf()).contentType("application/json").content("{\"requestId\":\"h1\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.scoreOrigin.scoreId").value(scoreId))
            .andExpect(jsonPath("$.data.messages[0].role").value("user")).andExpect(jsonPath("$.data.result").isEmpty()).andReturn().getResponse().getContentAsString();
        String fork = mapper.readTree(response).path("data").path("id").asText();
        mvc.perform(post("/api/ai-tools/copilot/conversations/" + fork + "/end").session(alice).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.result.status").value("READY"))
            .andExpect(jsonPath("$.data.result.proposal.baseVersionId").value("v1"))
            .andExpect(jsonPath("$.data.result.proposal.candidate.sections[0].content").value("承担前端页面开发工作。"));
        mvc.perform(get(root).session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data.messages").isEmpty());
        verify(ai, times(3)).complete(anyList());
    }
}
