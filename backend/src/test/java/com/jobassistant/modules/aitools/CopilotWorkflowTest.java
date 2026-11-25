package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Provider fixtures exercise orchestration; these are not live DeepSeek quality claims. */
class CopilotWorkflowTest {
    ObjectMapper mapper = new ObjectMapper();
    DeepSeekClient ai = mock(DeepSeekClient.class);
    ResumeApi resumes = mock(ResumeApi.class);
    ProfileApi profiles = mock(ProfileApi.class);
    AccountApi accounts = mock(AccountApi.class);
    ChatService chat = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes, profiles, accounts, mock(com.jobassistant.modules.jobs.api.JobsApi.class));
    static ResumeSnapshot base() { return new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "", "", "p1",
        List.of(new ResumeSnapshot.Section("s1", "项目", "负责前端页面开发。", List.of("f1")))); }
    static ProfileSnapshot facts() { return new ProfileSnapshot("p", "p1", List.of(new ProfileSnapshot.Fact("f1", "project", "负责前端页面开发。", true))); }
    static Start input() { return new Start(null, null, base(), facts(), true, true); }
    String edit(String text) { return "{\"requirements\":[\"润色职责\"],\"conflicts\":[],\"edits\":[{\"sectionId\":\"s1\",\"content\":\"" + text + "\",\"factIds\":[\"f1\"],\"reason\":\"表达精简\"}]}"; }
    String audit(String status, String quote) { return "{\"checks\":[{\"sectionId\":\"s1\",\"status\":\"" + status + "\",\"reason\":\"依据原文核对\",\"evidence\":[{\"factId\":\"f1\",\"quote\":\"" + quote + "\"}]}]}"; }
    void replies(String... values) { doAnswer(new org.mockito.stubbing.Answer<tools.jackson.databind.JsonNode>() {
        int index; public tools.jackson.databind.JsonNode answer(org.mockito.invocation.InvocationOnMock call) { return mapper.readTree(values[index++]); }
    }).when(ai).complete(anyList()); }
    Conversation discussed() {
        var s = chat.start("alice", input());
        return chat.message("alice", s.id(), new Message("m1", "润色但不增加事实"));
    }
    @Test void successfulLoopKeepsBaseAndIsIdempotentAndOwnerScoped() {
        replies("{\"reply\":\"可以仅调整表达。\"}", edit("承担前端页面开发工作。"), audit("SUPPORTED", "负责前端页面开发。"));
        var s = discussed();
        assertThat(s.base()).isEqualTo(base());
        assertThat(chat.message("alice", s.id(), new Message("m1", "润色但不增加事实")).messages()).hasSize(2);
        var ended = chat.finish("alice", s.id());
        assertThat(ended.result().status()).isEqualTo("READY");
        assertThat(ended.result().proposal().baseRevision()).isEqualTo("rev1");
        assertThat(ended.result().proposal().candidate().sections().getFirst().content()).isEqualTo("承担前端页面开发工作。");
        assertThat(ended.base()).isEqualTo(base());
        assertThat(chat.finish("alice", s.id()).taskId()).isEqualTo(ended.taskId());
        assertThat(chat.proposal("alice", ended.taskId())).isEqualTo(ended.result().proposal());
        assertThatThrownBy(() -> chat.get("bob", s.id())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> chat.proposal("bob", ended.taskId())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> chat.delete("bob", s.id())).isInstanceOf(CopilotException.class);
        verify(ai, times(3)).complete(anyList()); verifyNoInteractions(resumes, profiles, accounts);
    }
    @Test void formalCandidateReadsAdoptionFromDWithoutRequiringFreshFactsOrCallingAiAgain() {
        when(accounts.currentUser()).thenReturn(new CurrentUser("u1", "a", "USER"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(base()); when(profiles.getConfirmedSnapshot("u1")).thenReturn(facts());
        replies("{\"reply\":\"可以润色。\"}", edit("承担前端页面开发工作。"), audit("SUPPORTED", "负责前端页面开发。"));
        var s = chat.start("alice", new Start("r1", "v1", null, null, false, true));
        chat.message("alice", s.id(), new Message("m1", "润色但不增加事实"));
        var ended = chat.finish("alice", s.id());
        var receipt = new ResumeApi.ProposalAdoption("ADOPTED", "r1", "v2", 2, "AI 优化", java.time.Instant.now(), true);
        when(resumes.getProposalAdoption("r1", ended.taskId())).thenReturn(receipt);
        when(profiles.getConfirmedSnapshot("u1")).thenThrow(new AssertionError("历史查询不能重新校验事实"));
        var restarted = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes, profiles, accounts, mock(com.jobassistant.modules.jobs.api.JobsApi.class));
        restarted.setStore(chat.storage());
        assertThat(restarted.get("alice", s.id()).adoption()).isEqualTo(receipt);
        when(resumes.getProposalAdoption("r1", ended.taskId())).thenThrow(new com.jobassistant.shared.error.ModuleApiException(404, "RESUME_NOT_FOUND", "不存在"));
        assertThat(restarted.get("alice", s.id()).adoption().status()).isEqualTo("UNAVAILABLE");
        when(accounts.currentUser()).thenReturn(new CurrentUser("u2", "b", "USER"));
        assertThatThrownBy(() -> restarted.get("alice", s.id())).isInstanceOf(CopilotException.class);
        verify(ai, times(3)).complete(anyList());
    }
    @Test void evenApprovingModelCannotSneakInVueOrNumbers() {
        replies("{\"reply\":\"不能增加未确认事实。\"}", edit("使用 Vue 开发，效率提高 30%。"), audit("SUPPORTED", "负责前端页面开发。"));
        var s = discussed(); var result = chat.finish("alice", s.id()).result();
        assertThat(result.status()).isEqualTo("BLOCKED"); assertThat(result.proposal().candidate()).isNull();
        assertThat(String.join("", result.proposal().conflicts())).contains("vue", "30%");
    }
    @ParameterizedTest(name = "{0} → {1} ({2})")
    @CsvSource(delimiter = '|', value = {
        "负责测试应用程序。|Tested the application.|SUPPORTED",
        "根据结构化数据整理测试结果。|Compiled test results using structured data.|SUPPORTED",
        "协助项目负责人执行测试。|Assisted the project lead with testing.|SUPPORTED",
        "使用 Vue.js 和 C++ 进行开发。|Developed using Vue and C++.|SUPPORTED",
        "使用 kustomize 维护测试环境。|Maintained the test environment using kustomize.|SUPPORTED",
        "应用程序接口响应时间降低百分之30。|Reduced API response time by 30 percent.|SUPPORTED",
        "协助测试。|Used Vue for testing.|UNSUPPORTED",
        "协助测试。|Used kustomize for testing.|UNSUPPORTED",
        "协助测试。|Built a prototype using OpenTelemetry.|UNSUPPORTED",
        "负责测试。|Reduced test time by 30%.|UNSUPPORTED",
        "耗时 30 秒。|Completed in 30 ms.|UNSUPPORTED",
        "协助开发并执行测试。|Led the development team.|UNSUPPORTED",
        "协助开发并执行测试。|Independently developed the application.|UNSUPPORTED",
        "与项目负责人合作设计测试。|Assisted the project lead with test design.|SUPPORTED",
        "未使用 Vue，但使用 Java 完成开发。|Used Java for development.|SUPPORTED",
        "未使用 Vue，但使用 Java 完成开发。|Used Vue for development.|UNSUPPORTED",
        "未使用 Vue。|Did not use Vue.|SUPPORTED",
        "使用 Vue 完成开发。|Did not use Vue.|UNSUPPORTED",
        "使用 Vue，未使用 Java。|Did not use Vue.|UNSUPPORTED",
        "使用 Vue，未使用 Java。|Did not use Java.|SUPPORTED",
        "使用 Vue。未部署 Vue。|Did not use Vue.|UNSUPPORTED",
        "使用 Vue。未部署 Vue。|Did not deploy Vue.|SUPPORTED",
        "负责测试。未参与上线。|Did not test the application.|UNSUPPORTED",
        "负责测试。未参与上线。|Did not deploy the application.|SUPPORTED",
        "负责测试。未参与上线。|Deployed the application.|UNSUPPORTED",
        "主导团队开发。未参与测试。|Did not lead the team.|UNSUPPORTED",
        "未主导团队开发。参与测试。|Did not lead the team.|SUPPORTED",
        "未参与上线。|Deployed the application.|UNSUPPORTED",
        "主导团队开发。|Led the development team.|SUPPORTED"
    })
    void finalSaveChecksEnglishClaimsAgainstOriginalFactsEvenWhenTheReviewerApproves(
            String source, String claim, String expected) {
        replies(audit("SUPPORTED", source));
        var facts = new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "PROJECT", source, true)));
        var section = new ResumeSnapshot.Section("s1", "项目", claim, List.of("f1"));
        var api = new AiToolsService(chat, new FactCheckService(ai, mapper));
        assertThat(api.validateFacts(facts, List.of(section)).getFirst().status()).isEqualTo(expected);
    }

    @Test void aSkillNameInAHeadingCannotReverseANegativeOrUnmasteredSource() {
        var checker = new FactCheckService(ai, mapper);
        for (String text : List.of("Vue\n\n\n\n未使用 Vue。", "Vue\n\n\n\n已读文档。\nmastery=NOT_MASTERED")) {
            var facts = new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "SKILL", text, true)));
            replies(audit("SUPPORTED", "Vue"));
            var candidate = new ResumeSnapshot.Section("s1", "技能", "Used Vue in production.", List.of("f1"));
            assertThat(checker.check(facts, List.of(candidate)).getFirst().status()).isEqualTo("UNSUPPORTED");
        }
    }

    @Test void fluentEnglishStillRequiresAValidSourceQuoteAndSemanticApproval() {
        var section = new ResumeSnapshot.Section("s1", "项目", "Developed frontend pages.", List.of("f1"));
        var checker = new FactCheckService(ai, mapper);
        replies(audit("SUPPORTED", "不存在的证据。"), audit("UNSUPPORTED", "负责前端页面开发。"));
        assertThat(checker.check(facts(), List.of(section)).getFirst().status()).isEqualTo("UNSUPPORTED");
        assertThat(checker.check(facts(), List.of(section)).getFirst().status()).isEqualTo("UNSUPPORTED");
    }
    @Test void semanticConflictAndForgedQuoteAreBlocked() {
        replies("{\"reply\":\"需核对单位。\"}", edit("担任某科技公司项目经理。"), audit("UNSUPPORTED", "担任项目经理"));
        var s = discussed(); var result = chat.finish("alice", s.id()).result();
        assertThat(result.status()).isEqualTo("BLOCKED");
        assertThat(String.join("", result.proposal().conflicts())).contains("引用证据");
    }
    @Test void failureRetainsTurnsAndTaskIdAndRetryDoesNotDuplicate() {
        replies("{\"reply\":\"可以润色。\"}"); var s = discussed();
        doThrow(new CopilotException(504, "AI_TIMEOUT", "超时")).when(ai).complete(anyList());
        assertThatThrownBy(() -> chat.finish("alice", s.id())).isInstanceOf(CopilotException.class);
        var failed = chat.get("alice", s.id());
        assertThat(failed.state()).isEqualTo("END_FAILED"); assertThat(failed.messages()).hasSize(2); assertThat(failed.result()).isNull();
        replies(edit("承担前端页面开发工作。"), audit("SUPPORTED", "负责前端页面开发。"));
        assertThat(chat.finish("alice", s.id()).taskId()).isEqualTo(failed.taskId());
    }
    @Test void malformedOrHallucinatedSectionsCannotBecomeCandidates() {
        replies("{\"reply\":\"可以润色。\"}", "{\"requirements\":[\"润色\"],\"conflicts\":[],\"edits\":[{\"sectionId\":\"unknown\",\"content\":\"内容\",\"factIds\":[\"f1\"],\"reason\":\"原因\"}]}");
        var s = discussed(); assertThatThrownBy(() -> chat.finish("alice", s.id())).isInstanceOf(CopilotException.class);
        assertThat(chat.get("alice", s.id()).result()).isNull();
    }
    @Test void moduleContextUsesTrustedAccountAndRejectsStaleRevision() {
        when(accounts.currentUser()).thenReturn(new CurrentUser("u1", "a", "USER"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(base()); when(profiles.getConfirmedSnapshot("u1")).thenReturn(facts());
        replies("{\"reply\":\"可以润色。\"}");
        var s = chat.start("session", new Start("r1", "v1", null, null, false, true));
        assertThat(chat.list("session")).singleElement().satisfies(summary -> {
            assertThat(summary.resumeId()).isEqualTo("r1"); assertThat(summary.versionId()).isEqualTo("v1");
        });
        assertThat(chat.list("another-owner")).isEmpty();
        chat.message("session", s.id(), new Message("m1", "润色"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(new ResumeSnapshot("r1", "v1", "rev2", "zh-CN", "", "", "p1", base().sections()));
        assertThatThrownBy(() -> chat.finish("session", s.id())).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verify(ai, times(1)).complete(anyList());
    }
    @Test void duplicateFactIdsAndMissingConsentAreRejectedBeforeModelCall() {
        assertThatThrownBy(() -> chat.start("a", new Start(null, null, base(), facts(), true, false))).isInstanceOf(CopilotException.class);
        var duplicated = new ProfileSnapshot("p", "p1", List.of(facts().facts().getFirst(), facts().facts().getFirst()));
        assertThatThrownBy(() -> chat.start("a", new Start(null, null, base(), duplicated, true, true))).isInstanceOf(CopilotException.class);
        verifyNoInteractions(ai);
    }
    @Test void independentConversationsNeverMixMessages() {
        replies("{\"reply\":\"a回复\"}", "{\"reply\":\"b回复\"}");
        var a = chat.start("a", input()); var b = chat.start("a", input());
        chat.message("a", a.id(), new Message("a", "只在会话甲的秘密"));
        chat.message("a", b.id(), new Message("b", "只在会话乙的需求"));
        var captor = org.mockito.ArgumentCaptor.forClass(List.class); verify(ai, times(2)).complete(captor.capture());
        assertThat(captor.getAllValues().get(1).toString()).doesNotContain("秘密", "a回复");
    }
    @Test void contradictoryRequirementsBlockEvenOtherwiseSupportedEdits() {
        replies("{\"reply\":\"请澄清长度要求。\"}", edit("承担前端页面开发工作。").replace("\"conflicts\":[]", "\"conflicts\":[\"同时要求保留全文和删除全部项目内容，需澄清\"]"), audit("SUPPORTED", "负责前端页面开发。"));
        var s = discussed(); var result = chat.finish("alice", s.id()).result();
        assertThat(result.status()).isEqualTo("BLOCKED"); assertThat(result.proposal().candidate()).isNull();
    }
    @Test void endingStateCanBeReadAndConcurrentEndCannotCreateAnotherTask() throws Exception {
        replies("{\"reply\":\"可以润色。\"}"); var s = discussed();
        var entered = new java.util.concurrent.CountDownLatch(1); var release = new java.util.concurrent.CountDownLatch(1);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> {
            if (calls.getAndIncrement() == 0) { entered.countDown(); release.await(5, java.util.concurrent.TimeUnit.SECONDS); return mapper.readTree(edit("承担前端页面开发工作。")); }
            return mapper.readTree(audit("SUPPORTED", "负责前端页面开发。"));
        }).when(ai).complete(anyList());
        var future = java.util.concurrent.CompletableFuture.supplyAsync(() -> chat.finish("alice", s.id()));
        try {
            assertThat(entered.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var running = chat.get("alice", s.id()); assertThat(running.state()).isEqualTo("ENDING");
            assertThatThrownBy(() -> chat.finish("alice", s.id())).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.status()).isEqualTo(409));
            assertThatThrownBy(() -> chat.delete("alice", s.id())).isInstanceOf(CopilotException.class);
            release.countDown();
            assertThat(future.get(5, java.util.concurrent.TimeUnit.SECONDS).taskId()).isEqualTo(running.taskId());
            assertThat(calls.get()).isEqualTo(2);
        } finally { release.countDown(); }
    }
    @Test void publicAccountApiCannotReadLocalManualCandidate() {
        replies("{\"reply\":\"可以润色。\"}", edit("承担前端页面开发工作。"), audit("SUPPORTED", "负责前端页面开发。"));
        var s = discussed(); var taskId = chat.finish("alice", s.id()).taskId();
        when(accounts.currentUser()).thenReturn(new CurrentUser("u1", "a", "USER"));
        assertThatThrownBy(() -> chat.accountProposal(taskId)).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.status()).isEqualTo(404));
    }
}
