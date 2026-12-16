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
    @Test void unresolvedQuestionsOverrideEditAndBlockBothGenerationEntrypoints() {
        stream("""
            {"reply":"把目标岗位告诉我。","intent":"EDIT","questions":[{"prompt":"目标岗位？","kind":"PREFERENCE"}]}
            """);
        var session = chat.start("alice", input());
        var events = new ArrayList<String>();
        var asked = chat.streamMessage("alice", session.id(), new Message("mixed", "帮我优化"), (event, data) -> events.add(event));
        assertThat(asked.assistantIntent()).isEqualTo("CLARIFY");
        assertThat(asked.questions()).hasSize(1);
        assertThat(asked.taskId()).isNull();
        assertThat(events).contains("question");
        assertThatThrownBy(() -> chat.finish("alice", session.id())).isInstanceOfSatisfying(CopilotException.class,
            e -> assertThat(e.code()).isEqualTo("CLARIFICATION_REQUIRED"));
        verify(ai, never()).complete(anyList());

        // A legacy reply-only model can continue the discussion without silently clearing the question.
        when(ai.complete(anyList())).thenReturn(mapper.readTree("{\"reply\":\"可以先了解一下岗位。\"}"));
        var waiting = chat.message("alice", session.id(), new Message("discuss", "先讨论一下"));
        assertThat(waiting.questions()).isEqualTo(asked.questions());
        assertThatThrownBy(() -> chat.finish("alice", session.id())).isInstanceOf(CopilotException.class);
        verify(ai, times(1)).complete(anyList());

        // A free-text answer may resolve the pending question, including on the non-streaming endpoint.
        var fixtures = new CopilotWorkflowTest();
        when(ai.complete(anyList())).thenReturn(mapper.readTree("{\"reply\":\"将按该目标精简。\",\"intent\":\"EDIT\",\"questions\":[]}"),
            mapper.readTree(fixtures.edit("承担前端页面开发工作。")), mapper.readTree(fixtures.audit("SUPPORTED", "负责前端页面开发。")));
        var clarified = chat.message("alice", session.id(), new Message("clarified", "目标是前端开发，请精简课程项目。"));
        assertThat(clarified.questions()).isEmpty();
        assertThat(clarified.result()).isNull();
        assertThat(chat.finish("alice", session.id()).result().status()).isEqualTo("READY");
    }
    @Test void replaysAssistantHistoryAsJsonAndKeepsTheSavedConversationReadable() {
        var session = chat.start("alice", input());
        String reply = "请说明\n你在“验收”中的职责。";
        stream(mapper.writeValueAsString(Map.of("reply", reply)));
        var first = chat.streamMessage("alice", session.id(), new Message("first", "补充课程项目"), (event, data) -> {});
        assertThat(first.messages().getLast().content()).isEqualTo(reply);

        doAnswer(call -> {
            List<Map<String, String>> messages = call.getArgument(0);
            assertThat(messages.get(messages.size() - 3)).isEqualTo(Map.of("role", "user", "content", "补充课程项目"));
            var history = messages.get(messages.size() - 2);
            assertThat(history.get("role")).isEqualTo("assistant");
            assertThat(mapper.readTree(history.get("content")).path("reply").asText()).isEqualTo(reply);
            assertThat(messages.getLast()).isEqualTo(Map.of("role", "user", "content", "编写接口验收清单"));
            return mapper.readTree("{\"reply\":\"收到。\"}");
        }).when(ai).stream(anyList(), any());
        var next = chat.streamMessage("alice", session.id(), new Message("next", "编写接口验收清单"), (event, data) -> {});
        assertThat(next.messages()).hasSize(4);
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
        stream("""
            {"reply":"请补充项目结果和重点","intent":"CLARIFY","questions":[
             {"prompt":"项目结果是什么？","kind":"FACT","options":["完成演示"]},
             {"prompt":"希望突出哪方面？","kind":"PREFERENCE","options":[]},
             {"prompt":"总共有几名用户？","kind":"FACT","options":[]}]}
            """);
        var account = mock(com.jobassistant.modules.account.api.AccountApi.class);
        when(account.currentUser()).thenReturn(new com.jobassistant.modules.account.api.CurrentUser("u1", "student", "USER"));
        var profiles = mock(com.jobassistant.modules.profile.api.ProfileApi.class);
        var formal = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes,
            profiles, account, mock(com.jobassistant.modules.jobs.api.JobsApi.class));
        var base = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "", "", "1", List.of(new ResumeSnapshot.Section("s1", "项目", "负责前端页面开发。", List.of("f1"))));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(base);
        var facts = new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "project", "负责前端页面开发。", true))); when(profiles.getConfirmedSnapshot("u1")).thenReturn(facts);
        var session = formal.start("u1", new Start("r1", "v1", null, null, false, true, true, null));
        assertThat(session.allowAutonomousChanges()).isTrue();
        var asked = formal.streamMessage("u1", session.id(), new Message("q1", "请补充结果"), (event, data) -> {});
        var updated = new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "", "", "2", CopilotWorkflowTest.base().sections());
        var profile = new ProfileAnswerSync.Result(new ProfileSnapshot("p", "2", facts.facts()), new ConfirmedProfile("p", "2", ProfileDocument.empty().basics(), List.of(), ProfileDocument.empty().preferences(), new ProfileCheck(false, List.of())), List.of("f1"));
        when(profiles.supplementAnswers(eq("u1"), eq("p"), eq(1L), anyList())).thenReturn(profile);
        when(resumes.refreshAnswerFacts(any(), eq("2"), anyString())).thenReturn(updated);
        var q = asked.questions();
        var optedOut = formal.start("u1", new Start("r1", "v1", null, null, false, true));
        assertThat(optedOut.allowAutonomousChanges()).isFalse();
        assertThat(optedOut.shareResumeContact()).isFalse();
        var dialogOnly = formal.streamMessage("u1", optedOut.id(), new Message("m2", "先只讨论"), (event, data) -> {}).questions().getFirst();
        var kept = formal.syncAnswers("u1", optedOut.id(), new AnswerSyncRequest(
            List.of(new Answer(dialogOnly.id(), dialogOnly.prompt(), "只供本轮参考", null)), false, "no-sync"));
        assertThat(kept.messages().getLast().content()).contains("只供本轮参考");
        assertThat(kept.base()).isEqualTo(base);
        verify(profiles, never()).supplementAnswers(anyString(), anyString(), anyLong(), anyList());
        var request = new AnswerSyncRequest(List.of(new Answer(q.get(0).id(), q.get(0).prompt(), "完成演示", "f1"),
            new Answer(q.get(1).id(), q.get(1).prompt(), "突出职责", null),
            new Answer(q.get(2).id(), q.get(2).prompt(), "暂不确定，请先基于已有确认事实处理", null)), true, "submit-1");
        var result = formal.syncAnswers("u1", asked.id(), request);
        assertThat(formal.syncAnswers("u1", asked.id(), request)).isEqualTo(result);
        assertThat(result.messages().getLast().content()).contains("完成演示", "突出职责", "暂不确定");
        assertThat(result.questions()).isEmpty(); assertThat(result.base().versionId()).isEqualTo("v2");
        verify(profiles).supplementAnswers("u1", "p", 1L, List.of(new ProfileAnswerSync.Answer(q.getFirst().id(), asked.id(), "f1", "项目结果是什么？", "完成演示")));
        var changedConsent = new AnswerSyncRequest(request.answers(), false, request.requestId());
        assertThatThrownBy(() -> formal.syncAnswers("u1", asked.id(), changedConsent)).isInstanceOfSatisfying(CopilotException.class,
            e -> assertThat(e.code()).isEqualTo("ANSWER_REQUEST_CONFLICT"));
    }
    @Test void questionIdsRemainStableOnReplayAndDifferAcrossRoundsAndConversations() {
        stream("""
            {"reply":"请补充","intent":"CLARIFY","questions":[{"prompt":"想投什么岗位？","kind":"UNKNOWN"}]}
            """);
        var first = chat.start("alice", input());
        var second = chat.start("alice", input());
        var message = new Message("request-1", "请帮助修改");
        var a = chat.streamMessage("alice", first.id(), message, (event, data) -> {}).questions().getFirst();
        var replay = chat.streamMessage("alice", first.id(), message, (event, data) -> {}).questions().getFirst();
        var b = chat.streamMessage("alice", second.id(), message, (event, data) -> {}).questions().getFirst();
        var c = chat.streamMessage("alice", first.id(), new Message("request-2", "请再问一次"), (event, data) -> {}).questions().getFirst();
        assertThat(replay).isEqualTo(a);
        assertThat(List.of(a.id(), b.id(), c.id())).doesNotHaveDuplicates();
        assertThat(a.kind()).isEqualTo("PREFERENCE");
    }
    @Test void localAndLegacyQuestionCardsKeepAnswersOnlyInTheConversation() {
        var session = chat.start("alice", input());
        var store = chat.storage();
        var row = store.find(com.jobassistant.modules.aitools.repository.CopilotStore.Kind.CONVERSATION, "alice", session.id()).orElseThrow();
        var legacy = (tools.jackson.databind.node.ObjectNode) mapper.readTree(row.payload());
        legacy.remove("answerReceipts");
        legacy.putArray("questions").addObject().put("id", "q1").put("prompt", "语气？").putArray("options").add("正式");
        store.save(new com.jobassistant.modules.aitools.repository.CopilotStore.Entry(row.kind(), row.id(), row.owner(),
            row.parentId(), row.taskId(), row.requestId(), row.revision(), mapper.writeValueAsString(legacy), row.createdAt(), row.expiresAt()));
        assertThat(chat.get("alice", session.id()).questions().getFirst().kind()).isEqualTo("PREFERENCE");
        var oldRequest = new AnswerSyncRequest(List.of(new Answer("q1", "语气？", "正式", null)), true);
        var result = chat.syncAnswers("alice", session.id(), oldRequest);
        assertThat(chat.syncAnswers("alice", session.id(), oldRequest)).isEqualTo(result);
        assertThat(result.messages().getLast().content()).contains("语气？", "正式");
        stream("""
            {"reply":"请补充","intent":"CLARIFY","questions":[{"prompt":"结果？","kind":"FACT"}]}
            """);
        var newCard = chat.streamMessage("alice", session.id(), new Message("next", "继续"), (event, data) -> {}).questions().getFirst();
        assertThat(newCard.id()).isNotEqualTo("q1");
        var local = chat.syncAnswers("alice", session.id(), new AnswerSyncRequest(List.of(new Answer(newCard.id(), newCard.prompt(), "完成演示", null)), true));
        assertThat(local.base()).isEqualTo(session.base());
        assertThat(local.messages().getLast().content()).contains("完成演示");
        verifyNoInteractions(resumes);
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
