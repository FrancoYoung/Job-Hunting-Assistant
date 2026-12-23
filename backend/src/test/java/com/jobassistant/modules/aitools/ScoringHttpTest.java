package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.DeepSeekClient;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
    @MockitoSpyBean ResumeApi resumes;
    @MockitoSpyBean ProfileApi profiles;

    @Test void scorePanelShowsOnlyTheOwnersSavedRevisionAndRequiresThatRevisionOnSubmission() throws Exception {
        var alice = AccountTestLogin.register(mvc);
        var bob = AccountTestLogin.register(mvc);
        doReturn(CopilotWorkflowTest.base()).when(resumes).getCurrentSnapshot("r1");
        doReturn(CopilotWorkflowTest.facts()).when(profiles).getConfirmedSnapshot(anyString());
        doReturn(null).when(profiles).getConfirmedDetails(anyString());
        String conversations = "/api/ai-tools/copilot/conversations";
        var response = mvc.perform(post(conversations).session(alice).with(csrf()).contentType("application/json").content("""
            {"resumeId":"r1","versionId":"v1","externalProcessingConsent":true}
            """)).andExpect(status().isOk()).andReturn().getResponse();
        String path = conversations + "/" + mapper.readTree(response.getContentAsString()).path("data").path("id").asText();
        var section = new ResumeSnapshot.Section("s1", "新版项目", "负责前端页面开发。", java.util.List.of("f1"));
        doReturn(new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "", "", "p1", java.util.List.of(section)))
            .when(resumes).getCurrentSnapshot("r1");
        mvc.perform(get(path + "/score-panel").session(bob)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/score-panel").session(alice)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.versionId").value("v2")).andExpect(jsonPath("$.data.revision").value("rev2"))
            .andExpect(jsonPath("$.data.profileRevision").value("p1")).andExpect(jsonPath("$.data.reports").isEmpty())
            .andExpect(jsonPath("$.data.sections[0].title").value("新版项目"))
            .andExpect(jsonPath("$.data.sections[0].content").doesNotExist()).andExpect(jsonPath("$.data.facts").doesNotExist());
        mvc.perform(post(path + "/scores").session(alice).with(csrf()).contentType("application/json").content("""
            {"requestId":"old","externalProcessingConsent":true,"expectedVersionId":"v1","expectedRevision":"rev1"}
            """)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_SCORE"));
        verify(ai, never()).complete(anyList());
        when(ai.model()).thenReturn("deepseek-flash");
        doReturn(mapper.valueToTree(ScoringServiceTest.fixture(java.util.List.of()))).when(ai).complete(anyList());
        mvc.perform(post(path + "/scores").session(alice).with(csrf()).contentType("application/json").content("""
            {"requestId":"latest","externalProcessingConsent":true,"expectedVersionId":"v2","expectedRevision":"rev2"}
            """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.baseVersionId").value("v2"))
            .andExpect(jsonPath("$.data.baseRevision").value("rev2"));
        mvc.perform(get(path).session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data.base.versionId").value("v1"));
        verify(ai).complete(anyList());
    }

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
