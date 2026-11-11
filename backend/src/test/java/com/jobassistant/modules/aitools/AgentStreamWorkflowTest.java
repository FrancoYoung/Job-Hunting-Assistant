package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.service.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.function.Consumer;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentStreamWorkflowTest {
    final tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
    final DeepSeekClient ai = mock(DeepSeekClient.class);
    final com.jobassistant.modules.resume.api.ResumeApi resumes = mock(com.jobassistant.modules.resume.api.ResumeApi.class);
    final ChatService chat = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes,
        mock(com.jobassistant.modules.profile.api.ProfileApi.class), mock(com.jobassistant.modules.account.api.AccountApi.class), mock(com.jobassistant.modules.jobs.api.JobsApi.class));
    Start input() { return CopilotWorkflowTest.input(); }
    void stream(String json) {
        when(ai.stream(anyList(), any())).thenAnswer(i -> { Consumer<String> delta = i.getArgument(1); var output = mapper.readTree(json); delta.accept(output.path("reply").asText()); return output; });
    }
    @Test void questionsAreConcretePersistedAndReplayDoesNotCallProviderAgain() {
        stream("{\"reply\":\"你希望面向哪个岗位？\",\"intent\":\"CLARIFY\",\"questions\":[{\"prompt\":\"目标岗位是什么？\",\"options\":[\"前端开发\",\"软件测试\"]}]}");
        var session = chat.start("alice", input()); var events = new ArrayList<String>();
        var value = chat.streamMessage("alice", session.id(), new Message("m1", "帮我定向修改"), (event, data) -> events.add(event));
        assertThat(value.questions()).hasSize(1); assertThat(value.assistantIntent()).isEqualTo("CLARIFY");
        assertThat(value.result()).isNull(); assertThat(events).contains("delta", "question");
        chat.streamMessage("alice", session.id(), new Message("m1", "帮我定向修改"), (event, data) -> {});
        verify(ai, times(1)).stream(anyList(), any()); assertThat(chat.get("alice", session.id()).messages()).hasSize(2);
    }
    @Test void explicitEditAutomaticallyGeneratesCheckedCandidateButDoesNotWriteResume() {
        stream("{\"reply\":\"我会精简已有职责，不添加新事实。\",\"intent\":\"EDIT\",\"questions\":[]}");
        var fixtures = new CopilotWorkflowTest();
        doReturn(mapper.readTree(fixtures.edit("承担前端页面开发工作。")), mapper.readTree(fixtures.audit("SUPPORTED", "负责前端页面开发。"))).when(ai).complete(anyList());
        var s = chat.start("alice", input());
        var value = chat.streamMessage("alice", s.id(), new Message("edit1", "精简这份简历的项目描述"), (event, data) -> {});
        assertThat(value.state()).isEqualTo("ENDED"); assertThat(value.result().status()).isEqualTo("READY");
        verifyNoInteractions(resumes);
    }
    @Test void disconnectDoesNotPersistPartialTextOrConsumeIdempotencyId() {
        stream("{\"reply\":\"正在回复\",\"intent\":\"DISCUSS\",\"questions\":[]}");
        var s = chat.start("alice", input());
        assertThatThrownBy(() -> chat.streamMessage("alice", s.id(), new Message("cancel1", "看看简历"), (event, data) -> {
            if (event.equals("delta")) throw new CopilotException(499, "AI_CANCELLED", "断开");
        })).isInstanceOf(CopilotException.class);
        assertThat(chat.get("alice", s.id()).state()).isEqualTo("OPEN"); assertThat(chat.get("alice", s.id()).messages()).isEmpty();
    }
}
