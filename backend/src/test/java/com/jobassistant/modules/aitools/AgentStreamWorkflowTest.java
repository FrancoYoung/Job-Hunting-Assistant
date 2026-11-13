package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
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
    @Test void malformedOptionalEnvelopeKeepsSafeReplyInsteadOfDiscardingTheTurn() {
        stream("{\"reply\":\"我先基于现有资料说明。\",\"intent\":\"UNKNOWN\",\"questions\":\"not-an-array\"}");
        var session = chat.start("alice", input());
        var value = chat.streamMessage("alice", session.id(), new Message("m-safe", "先看看当前简历"), (event, data) -> {});
        assertThat(value.state()).isEqualTo("OPEN");
        assertThat(value.assistantIntent()).isEqualTo("DISCUSS");
        assertThat(value.questions()).isEmpty();
        assertThat(value.messages()).hasSize(2);
    }
    @Test void explicitQuestionAnswerCanSynchronizeProfileAndRebindResumeContext() {
        stream("{\"reply\":\"需要你补充项目结果。\",\"intent\":\"CLARIFY\",\"questions\":[{\"prompt\":\"项目结果是什么？\",\"options\":[\"完成演示\",\"尚未完成\"]}]}");
        var account = mock(com.jobassistant.modules.account.api.AccountApi.class);
        when(account.currentUser()).thenReturn(new com.jobassistant.modules.account.api.CurrentUser("u1", "student", "USER"));
        var profiles = mock(com.jobassistant.modules.profile.api.ProfileApi.class);
        var formal = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes,
            profiles, account, mock(com.jobassistant.modules.jobs.api.JobsApi.class));
        var base = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "", "", "1", List.of(new ResumeSnapshot.Section("s1", "项目", "负责前端页面开发。", List.of("f1"))));
        when(resumes.getSnapshot("r1", "v1")).thenReturn(base);
        var facts = new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "project", "负责前端页面开发。", true))); when(profiles.getConfirmedSnapshot("u1")).thenReturn(facts);
        var session = formal.start("u1", new Start("r1", "v1", null, null, false, true));
        assertThat(session.allowAutonomousChanges()).isTrue();
        var asked = formal.streamMessage("u1", session.id(), new Message("q1", "请补充结果"), (event, data) -> {});
        var updated = new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "", "", "2", CopilotWorkflowTest.base().sections());
        var profile = new ProfileAnswerSync.Result(new ProfileSnapshot("p", "2", facts.facts()), new ConfirmedProfile("p", "2", ProfileDocument.empty().basics(), List.of(), ProfileDocument.empty().preferences(), new ProfileCheck(false, List.of())), List.of("f1"));
        when(profiles.supplementAnswers(eq("u1"), eq("p"), eq(1L), anyList())).thenReturn(profile);
        when(resumes.refreshAnswerFacts(any(), eq("2"), anyString())).thenReturn(updated);
        var result = formal.syncAnswers("u1", asked.id(), new AnswerSyncRequest(List.of(new Answer("q1", "项目结果是什么？", "完成演示", "f1")), true));
        assertThat(result.questions()).isEmpty(); assertThat(result.base().versionId()).isEqualTo("v2");
        verify(profiles).supplementAnswers(eq("u1"), eq("p"), eq(1L), anyList());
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
