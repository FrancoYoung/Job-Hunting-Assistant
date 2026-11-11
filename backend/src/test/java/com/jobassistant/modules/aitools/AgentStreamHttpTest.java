package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.DeepSeekClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import java.util.function.Consumer;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AiToolsHttpTest
class AgentStreamHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean DeepSeekClient ai;
    @Test void realAuthenticatedPostStreamsEventsAndKeepsOwnershipCsrfAndIdempotency() throws Exception {
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        when(ai.stream(anyList(), any())).thenAnswer(i -> {
            Consumer<String> send = i.getArgument(1); send.accept("请确认"); send.accept("你的目标岗位。");
            return mapper.readTree("{\"reply\":\"请确认你的目标岗位。\",\"intent\":\"CLARIFY\",\"questions\":[{\"prompt\":\"这份简历投什么岗位？\",\"options\":[\"前端开发\",\"软件测试\"]}]}");
        });
        String created = mvc.perform(post("/api/ai-tools/copilot/conversations").session(alice).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(CopilotWorkflowTest.input()))).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(created).path("data").path("id").asText(), path = "/api/ai-tools/copilot/conversations/" + id + "/messages/stream";
        String body = "{\"requestId\":\"stream-1\",\"content\":\"帮我改简历\"}";
        mvc.perform(post(path).with(csrf()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).session(alice).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).session(bob).with(csrf()).contentType("application/json").content(body)).andExpect(status().isNotFound());
        var result = mvc.perform(post(path).session(alice).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/event-stream"))
            .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString();
        assertThat(result).contains("event: delta", "event: question", "event: done", "\"assistantIntent\":\"CLARIFY\"");
        mvc.perform(post(path).session(alice).with(csrf()).contentType("application/json").content(body)).andExpect(status().isOk());
        verify(ai, times(1)).stream(anyList(), any());
        mvc.perform(get("/api/ai-tools/copilot/conversations/" + id).session(alice)).andExpect(jsonPath("$.data.messages.length()").value(2));
    }
}
