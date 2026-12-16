package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.aitools.api.ChangeProposal;
import com.jobassistant.modules.aitools.domain.CopilotState.Session;
import com.jobassistant.modules.aitools.repository.CopilotStore;
import java.time.Duration;
import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.*;
import com.jobassistant.modules.jobs.api.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CompanyExperienceTest {
    final ObjectMapper mapper = new ObjectMapper();
    final DeepSeekClient ai = mock(DeepSeekClient.class);
    final ResumeApi resumes = mock(ResumeApi.class);
    final ProfileApi profiles = mock(ProfileApi.class);
    final AccountApi accounts = mock(AccountApi.class);
    final JobsApi jobs = mock(JobsApi.class);
    final ChatService chat = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes, profiles, accounts, jobs);
    final ResumeSnapshot base = new ResumeSnapshot("r", "v", "rev", "zh-CN", "t", "1", "1", List.of(new ResumeSnapshot.Section("s1", "页面项目", "负责页面开发。", List.of("f1"))));
    final String evidence = "接口项目 课程组 2025-01 2025-06 负责接口联调。";
    final ProfileSnapshot facts = new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "PROJECT", "页面项目 负责页面开发。", true), new ProfileSnapshot.Fact("f2", "PROJECT", evidence, true)));
    final JobTargetDetails target = new JobTargetDetails(new JobTarget("t", "1", "前端实习", "RECRUITMENT", List.of("接口联调"), List.of()), "虚构公司", "页面与接口协作", "岗位要求：接口联调", "https://example.test/jobs", null);
    @BeforeEach void setup() {
        when(accounts.currentUser()).thenReturn(new CurrentUser("alice", "test", "STUDENT"));
        when(resumes.getCurrentSnapshot("r")).thenReturn(base); when(profiles.getConfirmedSnapshot("alice")).thenReturn(facts);
        when(jobs.getTargetDetails("t")).thenReturn(target);
        var entry = new ProfileDocument.Experience("f2", ProfileDocument.Module.PROJECT, "", "接口项目", "课程组", "2025-01", "2025-06", "负责接口联调。", true, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, "负责接口联调。"));
        when(profiles.getConfirmedDetails("alice")).thenReturn(new ConfirmedProfile("p", "1", ProfileDocument.empty().basics(), List.of(entry), ProfileDocument.empty().preferences(), new ProfileCheck(false, List.of())));
    }
    Conversation start() { return chat.start("USER:alice", new Start("r", "v", null, null, false, true, "t")); }
    void replies(String... json) {
        var index = new java.util.concurrent.atomic.AtomicInteger(); doAnswer(call -> mapper.readTree(json[index.getAndIncrement()])).when(ai).complete(anyList());
    }
    @Test void analysisCarriesFrozenCompanyAndValidUnusedFactIds() {
        replies("{\"gaps\":[{\"requirement\":\"接口联调\",\"status\":\"AVAILABLE\",\"factIds\":[\"f2\"],\"reason\":\"确认经历有接口协作\",\"question\":\"\"}]}");
        var s = start(); var analyzed = chat.analyze("USER:alice", s.id());
        assertThat(analyzed.analysis().gaps().getFirst().factIds()).containsExactly("f2"); assertThat(analyzed.target()).isEqualTo(target);
        assertThat(chat.analyze("USER:alice", s.id()).analysis()).isEqualTo(analyzed.analysis());
        var capture = org.mockito.ArgumentCaptor.forClass(List.class); verify(ai).complete(capture.capture());
        assertThat(capture.getValue().toString()).contains("虚构公司", "岗位要求：接口联调");
    }
    @Test void fabricatedOrAlreadyUsedEvidenceCannotBeRecommendedAsOmitted() {
        replies("{\"gaps\":[{\"requirement\":\"接口联调\",\"status\":\"AVAILABLE\",\"factIds\":[\"invented\"],\"reason\":\"错误\",\"question\":\"\"}]}");
        var s = start(); assertThatThrownBy(() -> chat.analyze("USER:alice", s.id())).isInstanceOf(CopilotException.class);
        assertThat(chat.get("USER:alice", s.id()).analysis()).isNull(); assertThat(chat.get("USER:alice", s.id()).state()).isEqualTo("OPEN");
        replies("{\"gaps\":[{\"requirement\":\"接口联调\",\"status\":\"AVAILABLE\",\"factIds\":[\"f1\"],\"reason\":\"错误\",\"question\":\"\"}]}");
        assertThatThrownBy(() -> chat.analyze("USER:alice", s.id())).isInstanceOf(CopilotException.class);
    }
    @Test void confirmedAnswerRecomputesTheGapAndReadsTheNewEvidence() {
        String owner = "USER:alice";
        var initial = new ProfileSnapshot("p", "1", List.of(facts.facts().getFirst()));
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(initial);
        var s = start();
        replies("""
            {"gaps":[{"requirement":"接口联调","status":"MISSING","factIds":[],"reason":"旧资料没有接口经历","question":"是否参与过？"}]}
            """, """
            {"gaps":[{"requirement":"接口联调","status":"AVAILABLE","factIds":["f2"],"reason":"补充回答有接口经历","question":""}]}
            """);
        assertThat(chat.analyze(owner, s.id()).analysis().gaps().getFirst().status()).isEqualTo("MISSING");
        when(ai.stream(anyList(), any())).thenReturn(mapper.readTree("""
            {"reply":"请确认经历","intent":"CLARIFY","questions":[{"kind":"FACT","prompt":"参与过接口联调吗？","options":[]}]}
            """));
        var asked = chat.streamMessage(owner, s.id(), new Message("ask", "补充项目"), (type, data) -> {});
        var question = asked.questions().getFirst();
        var revisedFacts = new ProfileSnapshot("p", "2", facts.facts());
        var revisedBase = new ResumeSnapshot("r", "v2", "rev2", "zh-CN", "t", "1", "2", base.sections());
        var details = profiles.getConfirmedDetails("alice");
        var revisedDetails = new ConfirmedProfile("p", "2", details.basics(), details.experiences(), details.preferences(), details.completeness());
        when(profiles.supplementAnswers(eq("alice"), eq("p"), eq(1L), anyList()))
            .thenReturn(new ProfileAnswerSync.Result(revisedFacts, revisedDetails, List.of("f2")));
        when(resumes.refreshAnswerFacts(eq(base), eq("2"), anyString())).thenReturn(revisedBase);
        var sync = new AnswerSyncRequest(List.of(new Answer(question.id(), question.prompt(), "负责接口联调。", null)), true, "submit");
        assertThat(chat.syncAnswers(owner, s.id(), sync).analysis()).isNull();
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(revisedFacts);
        when(resumes.getCurrentSnapshot("r")).thenReturn(revisedBase);
        var updated = chat.analyze(owner, s.id()).analysis();
        assertThat(updated.profileRevision()).isEqualTo("2");
        assertThat(updated.gaps().getFirst().status()).isEqualTo("AVAILABLE");
        assertThat(chat.get(owner, s.id()).analysis()).isEqualTo(updated);
        org.mockito.ArgumentCaptor<List<Map<String, String>>> prompts = org.mockito.ArgumentCaptor.captor();
        verify(ai, times(2)).complete(prompts.capture());
        assertThat(prompts.getAllValues().getLast().get(1).get("content")).contains("f2", "负责接口联调").doesNotContain("旧资料没有接口经历");
    }

    @Test void historicalAnalysisWithUnknownOrDifferentRevisionIsNotReturnedOrSentToTheModel() {
        String owner = "USER:alice";
        for (String revision : List.of("", "prior-revision")) {
            var s = start();
            var stored = chat.storage().find(CopilotStore.Kind.CONVERSATION, owner, s.id()).orElseThrow();
            var payload = mapper.readValue(stored.payload(), tools.jackson.databind.node.ObjectNode.class);
            var previous = payload.putObject("analysis");
            previous.putArray("gaps").addObject().put("requirement", "过期分析内容").put("status", "MISSING");
            if (!revision.isEmpty()) previous.put("profileRevision", revision);
            chat.storage().save(new CopilotStore.Entry(stored.kind(), s.id(), owner, null, null, null, stored.revision(),
                mapper.writeValueAsString(payload), stored.createdAt(), stored.expiresAt()));
            assertThat(chat.get(owner, s.id()).analysis()).isNull();
            when(ai.complete(anyList())).thenAnswer(call -> {
                assertThat(call.getArgument(0).toString()).doesNotContain("过期分析内容", "experienceAnalysis");
                return mapper.readTree("""
                    {"gaps":[{"requirement":"接口联调","status":"AVAILABLE","factIds":["f2"],"reason":"确认经历有接口协作","question":""}]}
                    """);
            });
            assertThat(chat.analyze(owner, s.id()).analysis().gaps().getFirst().status()).isEqualTo("AVAILABLE");
        }
    }
    @Test void newExperienceRetainsConfirmedMetadataAndNeverWritesResume() {
        String audit = mapper.writeValueAsString(Map.of("checks", List.of(Map.of("sectionId", "new", "status", "SUPPORTED", "reason", "事实支持", "evidence", List.of(Map.of("factId", "f2", "quote", evidence))))));
        replies("{\"reply\":\"可以补入已确认经历。\"}", "{\"requirements\":[\"补入接口经历\"],\"conflicts\":[],\"edits\":[{\"operation\":\"ADD\",\"sectionId\":\"new\",\"title\":\"不可信模型标题\",\"content\":\"承担接口联调工作。\",\"factIds\":[\"f2\"],\"reason\":\"对应岗位接口要求\"}]}", audit);
        var s = start(); chat.message("USER:alice", s.id(), new Message("m1", "补入已确认接口经历"));
        var result = chat.finish("USER:alice", s.id()).result(); assertThat(result.status()).isEqualTo("READY");
        var added = result.proposal().candidate().sections().getLast(); assertThat(added.title()).isEqualTo("接口项目"); assertThat(added.organization()).isEqualTo("课程组"); assertThat(added.startDate()).isEqualTo("2025-01");
        assertThat(result.proposal().candidate().sections()).hasSize(2); assertThat(chat.get("USER:alice", s.id()).base()).isEqualTo(base);
    }
    @Test void unchangedUpdateAndAlreadyIncludedExperienceProduceNoCandidateOrAudit() {
        replies("{\"reply\":\"已了解。\"}", """
            {"requirements":["调整项目"],"conflicts":[],"edits":[
              {"operation":"UPDATE","sectionId":"s1","content":"负责页面开发。","factIds":["f1"],"reason":"原样返回"},
              {"operation":"ADD","sectionId":"new","content":"页面开发。","factIds":["f1"],"reason":"重复补入页面项目"}]}
            """);
        var session = start();
        chat.message("USER:alice", session.id(), new Message("request", "调整项目"));
        var result = chat.finish("USER:alice", session.id()).result();
        assertThat(result.status()).isEqualTo("BLOCKED");
        assertThat(result.proposal().candidate()).isNull();
        assertThat(result.proposal().changes()).isEmpty();
        assertThat(result.proposal().conflicts()).anyMatch(message -> message.contains("没有需要采纳的新修改"));
        verify(ai, times(2)).complete(anyList());
    }
    @Test void mixedEditsOnlyIncludeAndAuditTheSingleNewExperience() {
        String audit = mapper.writeValueAsString(Map.of("checks", List.of(Map.of("sectionId", "added", "status", "SUPPORTED",
            "reason", "接口经历", "evidence", List.of(Map.of("factId", "f2", "quote", evidence))))));
        replies("{\"reply\":\"已了解。\"}", """
            {"requirements":["补入遗漏经历"],"conflicts":[],"edits":[
              {"operation":"ADD","sectionId":"added","content":"承担接口联调工作。","factIds":["f2"],"reason":"补入接口经历"},
              {"operation":"UPDATE","sectionId":"s1","content":"负责页面开发。","factIds":["f1"],"reason":"无改动"},
              {"operation":"ADD","sectionId":"duplicate","content":"承担接口联调工作。","factIds":["f2"],"reason":"重复接口经历"},
              {"operation":"ADD","sectionId":"existing","content":"页面开发。","factIds":["f1"],"reason":"重复页面经历"}]}
            """, audit);
        var session = start();
        chat.message("USER:alice", session.id(), new Message("request", "补入遗漏经历"));
        var result = chat.finish("USER:alice", session.id()).result();
        assertThat(result.status()).isEqualTo("READY");
        assertThat(result.proposal().candidate().sections()).extracting(ResumeSnapshot.Section::sectionId).containsExactly("s1", "added");
        assertThat(result.proposal().changes()).containsExactly("added：补入接口经历");
        assertThat(result.checks()).extracting(Check::sectionId).containsExactly("added");
    }
    @Test void additionCannotRepeatEvidenceCitedByAnUpdateLaterInTheBatch() {
        String audit = mapper.writeValueAsString(Map.of("checks", List.of(Map.of("sectionId", "s1", "status", "SUPPORTED",
            "reason", "页面项目及接口经历", "evidence", List.of(Map.of("factId", "f1", "quote", "页面项目"), Map.of("factId", "f2", "quote", evidence))))));
        replies("{\"reply\":\"已了解。\"}", """
            {"requirements":["突出接口联调"],"conflicts":[],"edits":[
              {"operation":"ADD","sectionId":"new","content":"负责接口联调。","factIds":["f2"],"reason":"补入接口经历"},
              {"operation":"UPDATE","sectionId":"s1","content":"负责页面开发及接口联调。","factIds":["f1","f2"],"reason":"在已有段落中突出接口联调"}]}
            """, audit);
        var session = start();
        chat.message("USER:alice", session.id(), new Message("request", "突出接口联调"));
        var result = chat.finish("USER:alice", session.id()).result();
        assertThat(result.status()).isEqualTo("READY");
        assertThat(result.proposal().candidate().sections()).singleElement().satisfies(section -> {
            assertThat(section.sectionId()).isEqualTo("s1");
            assertThat(section.factIds()).containsExactly("f1", "f2");
        });
        assertThat(result.checks()).extracting(Check::sectionId).containsExactly("s1");
    }
    private Session legacyReady(List<ResumeSnapshot.Section> edited) {
        var session = new Session("USER:alice", "MODULE_SNAPSHOT", base, facts, Duration.ofDays(1));
        session.allowAutonomousChanges = true; session.accountId = "alice"; session.taskId = UUID.randomUUID().toString(); session.state = "ENDED";
        var sections = new ArrayList<>(base.sections());
        for (var section : edited) {
            sections.removeIf(old -> old.sectionId().equals(section.sectionId()));
            sections.add(section);
        }
        var snapshot = new ResumeSnapshot("r", "v", "rev", "zh-CN", "t", "1", "1", sections);
        var reasons = edited.stream().map(section -> section.sectionId() + "：说明").toList();
        var checks = edited.stream().map(section -> new Check(section.sectionId(), "SUPPORTED", section.factIds(), "依据", List.of())).toList();
        var proposal = new ChangeProposal(session.taskId, "v", "rev", snapshot, reasons, List.of());
        session.result = new Result("READY", session.source, List.of("调整简历"), checks, proposal);
        chat.storage().save(new CopilotStore.Entry(CopilotStore.Kind.CONVERSATION, session.id, session.owner, null, session.taskId,
            null, 0, mapper.writeValueAsString(session), session.createdAt, session.expires));
        return session;
    }

    @Test void storedMixedCandidateHasTheSameSelectableEditsForHistoryAndFormalAdoption() {
        var original = base.sections().getFirst();
        var alreadyUsed = new ResumeSnapshot.Section("again", "已有项目", "同一内容", List.of("f1"));
        var addition = new ResumeSnapshot.Section("added", "接口项目", "负责接口联调。", List.of("f2"));
        var duplicated = new ResumeSnapshot.Section("copy", "重复接口项目", "再次写入", List.of("f2"));
        var legacy = legacyReady(List.of(original, alreadyUsed, addition, duplicated));
        when(resumes.getProposalAdoption("r", legacy.taskId)).thenReturn(new ResumeApi.ProposalAdoption("NOT_ADOPTED", "r", null, 0, null, null, false));

        var viewed = chat.get(legacy.owner, legacy.id).result();
        assertThat(viewed.proposal().candidate().sections()).containsExactly(original, addition);
        assertThat(viewed.proposal().changes()).containsExactly("added：说明");
        assertThat(viewed.checks()).extracting(Check::sectionId).containsExactly("added");
        assertThat(chat.finish(legacy.owner, legacy.id).result()).isEqualTo(viewed);
        assertThat(chat.proposal(legacy.owner, legacy.taskId)).isEqualTo(viewed.proposal());
        assertThat(chat.accountProposal(legacy.taskId)).isEqualTo(viewed.proposal());

        when(resumes.getProposalAdoption("r", legacy.taskId)).thenReturn(new ResumeApi.ProposalAdoption("ADOPTED", "r", "saved-v2", 2, "已采纳", null, true));
        assertThat(chat.get(legacy.owner, legacy.id).result()).isEqualTo(legacy.result);
        assertThat(chat.proposal(legacy.owner, legacy.taskId)).isEqualTo(legacy.result.proposal());
        assertThat(chat.accountProposal(legacy.taskId)).isEqualTo(legacy.result.proposal());
        verifyNoInteractions(ai);
    }

    @Test void storedNoOpCannotBeAdoptedAndUnavailableReceiptsKeepTheArchivedDisplay() {
        var legacy = legacyReady(List.of(base.sections().getFirst()));
        when(resumes.getProposalAdoption("r", legacy.taskId)).thenReturn(new ResumeApi.ProposalAdoption("NOT_ADOPTED", "r", null, 0, null, null, false));
        var queue = mock(com.jobassistant.modules.aitools.repository.ResumeAdoptionQueue.class);
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "adoptionQueue", queue);
        var history = chat.get(legacy.owner, legacy.id);
        assertThat(history.autoAdoption()).isNull();
        verifyNoInteractions(queue);
        var result = history.result();
        assertThat(result.status()).isEqualTo("BLOCKED");
        assertThat(result.proposal().candidate()).isNull();
        assertThat(result.proposal().conflicts()).singleElement().asString().contains("没有需要采纳");
        assertThat(chat.accountProposal(legacy.taskId)).isEqualTo(result.proposal());

        when(resumes.getProposalAdoption("r", legacy.taskId)).thenReturn(new ResumeApi.ProposalAdoption("UNAVAILABLE", "r", null, 0, null, null, false));
        assertThat(chat.get(legacy.owner, legacy.id).result()).isEqualTo(legacy.result);
        assertThatThrownBy(() -> chat.accountProposal(legacy.taskId)).isInstanceOfSatisfying(CopilotException.class,
            error -> assertThat(error.code()).isEqualTo("ADOPTION_UNAVAILABLE"));
        verifyNoInteractions(ai);
    }
    private ResumeSnapshot movedCurrent() {
        return new ResumeSnapshot(base.resumeId(), "new-current", "rev-next", base.language(), base.targetId(),
            base.targetRevision(), base.profileRevision(), base.sections());
    }
    private JobTargetDetails changedTarget() {
        return new JobTargetDetails(new JobTarget("t", "2", "更新岗位", "JD", List.of("不同要求"), List.of()), "", "", "", "", null);
    }
    @Test void historicalSnapshotRemainsReadableButCannotStartOrContinueWork() {
        replies("{\"reply\":\"可以润色。\"}");
        var session = start();
        var initial = new Message("m1", "先讨论");
        var answered = chat.message("USER:alice", session.id(), initial);
        when(resumes.getSnapshot("r", "v")).thenReturn(base);
        when(resumes.getCurrentSnapshot("r")).thenReturn(movedCurrent());
        assertThatThrownBy(this::start).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        assertThat(chat.get("USER:alice", session.id()).messages()).isEqualTo(answered.messages());
        assertThat(chat.message("USER:alice", session.id(), initial).messages()).isEqualTo(answered.messages());
        assertThatThrownBy(() -> chat.message("USER:alice", session.id(), new Message("m2", "再润色"))).isInstanceOfSatisfying(
            CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verify(ai, times(1)).complete(anyList());
    }
    @Test void targetRevisionIsCheckedBeforeGenerationAndAgainBeforeAudit() {
        replies("{\"reply\":\"可以。\"}");
        var session = start();
        chat.message("USER:alice", session.id(), new Message("msg", "润色"));
        when(jobs.getTargetDetails("t")).thenReturn(changedTarget());
        assertThatThrownBy(() -> chat.finish("USER:alice", session.id())).isInstanceOfSatisfying(
            CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verify(ai, times(1)).complete(anyList());

        when(jobs.getTargetDetails("t")).thenReturn(target);
        doAnswer(call -> {
            when(jobs.getTargetDetails("t")).thenReturn(changedTarget());
            return mapper.readTree("""
                {"requirements":["润色"],"conflicts":[],"edits":[{"sectionId":"s1","content":"承担页面开发。","factIds":["f1"],"reason":"精简"}]}
                """);
        }).when(ai).complete(anyList());
        assertThatThrownBy(() -> chat.finish("USER:alice", session.id())).isInstanceOfSatisfying(
            CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verify(ai, times(2)).complete(anyList());
        assertThat(chat.get("USER:alice", session.id()).result()).isNull();
    }
    @Test void changedPointerWhileWaitingForPublicationCannotCommitAuditedCandidate() {
        replies("{\"reply\":\"可以。\"}");
        var session = start();
        chat.message("USER:alice", session.id(), new Message("msg", "润色"));
        var checked = new java.util.concurrent.atomic.AtomicBoolean();
        var guard = mock(AiToolsAccountAccess.class);
        doAnswer(call -> {
            if (checked.get()) when(resumes.getCurrentSnapshot("r")).thenReturn(movedCurrent());
            return call.getArgument(1, java.util.function.Supplier.class).get();
        }).when(guard).publish(eq("USER:alice"), any());
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "publication", guard);
        doReturn(mapper.readTree("""
            {"requirements":["润色"],"conflicts":[],"edits":[{"sectionId":"s1","content":"承担页面开发。","factIds":["f1"],"reason":"精简"}]}
            """)).doAnswer(call -> {
                checked.set(true);
                return mapper.readTree("""
                    {"checks":[{"sectionId":"s1","status":"SUPPORTED","reason":"有依据","evidence":[{"factId":"f1","quote":"页面项目"}]}]}
                    """);
            }).when(ai).complete(anyList());
        assertThatThrownBy(() -> chat.finish("USER:alice", session.id())).isInstanceOfSatisfying(
            CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        assertThat(checked).isTrue();
        assertThat(chat.get("USER:alice", session.id()).result()).isNull();
    }
    @Test void changedTargetIsRejectedBeforeSendingAnyMorePrivateText() {
        var s = start(); when(jobs.getTargetDetails("t")).thenReturn(new JobTargetDetails(new JobTarget("t", "2", "更新岗位", "RECRUITMENT", List.of("不同要求"), List.of()), "虚构公司", "", "", "", null));
        assertThatThrownBy(() -> chat.analyze("USER:alice", s.id())).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verifyNoInteractions(ai);
    }
    @Test void changedFactsDuringAnalysisNeverPublishAnOutdatedRecommendation() {
        var s = start(); when(ai.complete(anyList())).thenAnswer(call -> {
            when(profiles.getConfirmedSnapshot("alice")).thenReturn(new ProfileSnapshot("p", "2", facts.facts()));
            return mapper.readTree("{\"gaps\":[{\"requirement\":\"接口联调\",\"status\":\"MISSING\",\"factIds\":[],\"reason\":\"缺少证据\",\"question\":\"是否参与过接口联调？\"}]}");
        });
        assertThatThrownBy(() -> chat.analyze("USER:alice", s.id())).isInstanceOf(CopilotException.class); assertThat(chat.get("USER:alice", s.id()).analysis()).isNull();
    }
}
