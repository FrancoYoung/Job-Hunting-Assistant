package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.api.ScoreModels;
import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.repository.CopilotStore;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.*;
import com.jobassistant.modules.jobs.api.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Explicit provider fixtures, not production fallback scores or live DeepSeek claims. */
class ScoringServiceTest {
    final ObjectMapper mapper = new ObjectMapper();
    final DeepSeekClient ai = mock(DeepSeekClient.class);
    final ResumeApi resumes = mock(ResumeApi.class); final ProfileApi profiles = mock(ProfileApi.class);
    final AccountApi accounts = mock(AccountApi.class); final JobsApi jobs = mock(JobsApi.class);
    final ChatService chat = new ChatService(ai, new FactCheckService(ai, mapper), mapper, resumes, profiles, accounts, jobs);
    final ScoringService scoring = new ScoringService(chat, ai, jobs, mapper);
    @BeforeEach void model() { when(ai.model()).thenReturn("deepseek-flash"); }
    String start() { return chat.start("alice", CopilotWorkflowTest.input()).id(); }
    static Map<String, Object> fixture(List<String> statuses) {
        return fixture(statuses, "s1", "负责前端页面开发。");
    }
    static Map<String, Object> fixture(List<String> statuses, String sectionId, String text) {
        var quote = Map.of("sectionId", sectionId, "quote", text, "factIds", List.of("f1"));
        var dimensions = new ArrayList<Map<String, Object>>();
        var codes = List.of("clarity", "structure", "evidence", "specificity");
        for (int i = 0; i < codes.size(); i++) dimensions.add(Map.of("code", codes.get(i), "level", 4 - i, "reason", "仅依据提供内容审阅", "evidence", List.of(quote)));
        var requirements = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < statuses.size(); i++) requirements.add(Map.of("id", "r" + (i + 1), "status", statuses.get(i), "reason", "依据简历片段及关联事实判断", "evidence", List.of(quote)));
        return Map.of("overall", 999, "dimensions", dimensions, "requirements", requirements,
            "suggestions", List.of(Map.of("dimension", "clarity", "sectionId", sectionId, "issue", "职责描述可更简洁", "action", "仅精简已有职责表达，不添加技能或数字", "kind", "REPHRASE", "factIds", List.of("f1"))));
    }
    void output(List<String> statuses) { doReturn(mapper.valueToTree(fixture(statuses))).when(ai).complete(anyList()); }
    ScoreModels.Request request(String id, JobTarget target) { return new ScoreModels.Request(id, target, true); }

    private static final String OWNER = "USER:alice";
    private static final String VERSION_EMAIL = "resume-version@example.test";
    private static final List<ProfileSnapshot.Fact> PRIVATE_CONTACTS = List.of(
        new ProfileSnapshot.Fact("p:name", "BASIC", "name=档案姓名样例", true),
        new ProfileSnapshot.Fact("p:phone", "BASIC", "phone=00000000001", true),
        new ProfileSnapshot.Fact("p:email", "BASIC", "email=profile-only@example.test", true),
        new ProfileSnapshot.Fact("p:city", "BASIC", "city=档案城市样例", true));

    private ProfileSnapshot profileWithContacts() {
        var facts = new ArrayList<>(CopilotWorkflowTest.facts().facts());
        facts.addAll(PRIVATE_CONTACTS);
        return new ProfileSnapshot("p", "p1", facts);
    }

    private String startFormal(String email) {
        when(accounts.currentUser()).thenReturn(new CurrentUser("alice", "student", "USER"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(CopilotWorkflowTest.base());
        when(resumes.getContact("r1", "v1")).thenReturn(new ResumeModels.Contact("", "", email, ""));
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(profileWithContacts());
        return chat.start(OWNER, new Start("r1", "v1", null, null, false, true, true, null, true, CopilotWorkflowTest.base().revision())).id();
    }

    private void assertOnlyExperienceEvidence(List<Map<String, String>> messages) {
        var transmitted = mapper.writeValueAsString(messages);
        for (var fact : PRIVATE_CONTACTS) {
            var fieldValue = fact.originalText().substring(fact.originalText().indexOf('=') + 1);
            assertThat(transmitted).doesNotContain(fieldValue, fact.factId());
        }
        assertThat(transmitted).contains("负责前端页面开发。");
    }

    @Test void contactOptInAppliesOnlyToTheOriginalChatAndNeverToScoringFollowUpsOrAudit() {
        String id = startFormal(VERSION_EMAIL);
        when(ai.stream(anyList(), any())).thenReturn(mapper.readTree(
            "{\"reply\":\"已读取版本。\",\"intent\":\"DISCUSS\",\"questions\":[]}"));
        chat.streamMessage(OWNER, id, new Message("m1", "请核对版本联系方式"), (event, data) -> {});
        output(List.of());
        var report = scoring.score(OWNER, id, request("score", null));
        var fork = scoring.optimize(OWNER, report.id(), report.suggestions().getFirst().id(), new ScoreModels.Handoff("handoff"));
        assertThat(fork.shareResumeContact()).isFalse();
        assertThat(fork.allowAutonomousChanges()).isFalse();
        chat.streamMessage(OWNER, fork.id(), new Message("m2", "请核对版本联系方式"), (event, data) -> {});

        when(ai.complete(anyList())).thenReturn(mapper.readTree("""
            {"checks":[{"sectionId":"s1","status":"SUPPORTED","reason":"有原文",
            "evidence":[{"factId":"f1","quote":"负责前端页面开发。"}]}]}
            """));
        var checks = new FactCheckService(ai, mapper).check(profileWithContacts(), CopilotWorkflowTest.base().sections());
        assertThat(checks.getFirst().status()).isEqualTo("SUPPORTED");

        ArgumentCaptor<List<Map<String, String>>> chats = ArgumentCaptor.captor();
        verify(ai, times(2)).stream(chats.capture(), any());
        for (var messages : chats.getAllValues()) assertOnlyExperienceEvidence(messages);
        assertThat(chats.getAllValues().getFirst().get(1).get("content")).contains(VERSION_EMAIL);
        assertThat(chats.getAllValues().getLast().get(1).get("content")).doesNotContain(VERSION_EMAIL, "resumeContact");
        ArgumentCaptor<List<Map<String, String>>> evaluations = ArgumentCaptor.captor();
        verify(ai, times(2)).complete(evaluations.capture());
        for (var messages : evaluations.getAllValues()) {
            assertOnlyExperienceEvidence(messages);
            assertThat(messages.get(1).get("content")).doesNotContain(VERSION_EMAIL);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {VERSION_EMAIL, ""})
    void historicalSessionsWithoutConsentDoNotForwardEvenPreviouslyStoredContact(String email) {
        String id = startFormal(email);
        var store = chat.storage();
        var entry = store.find(CopilotStore.Kind.CONVERSATION, OWNER, id).orElseThrow();
        var historical = mapper.readValue(entry.payload(), tools.jackson.databind.node.ObjectNode.class);
        historical.remove("shareResumeContact");
        historical.set("facts", mapper.valueToTree(profileWithContacts()));
        store.save(new CopilotStore.Entry(entry.kind(), entry.id(), entry.owner(), entry.parentId(), entry.taskId(),
            entry.requestId(), entry.revision(), mapper.writeValueAsString(historical), entry.createdAt(), entry.expiresAt()));
        when(ai.complete(anyList())).thenReturn(mapper.readTree("{\"reply\":\"已核对。\"}"));
        chat.message(OWNER, id, new Message("m1", "简历上填写的邮箱是什么？"));
        ArgumentCaptor<List<Map<String, String>>> chatMessages = ArgumentCaptor.captor();
        verify(ai).complete(chatMessages.capture());
        var messages = chatMessages.getValue();
        assertOnlyExperienceEvidence(messages);
        String content = messages.get(1).get("content");
        var sent = mapper.readTree(content.substring(content.indexOf('{')));
        assertThat(sent.has("resumeContact")).isFalse();
        assertThat(content).doesNotContain(VERSION_EMAIL);
    }
    @Test void defaultChatDoesNotFetchResumeContactAndRejectsEditsWithinTheSameVersion() {
        startFormal(VERSION_EMAIL);
        clearInvocations(resumes);
        var session = chat.start(OWNER, new Start("r1", "v1", null, null, false, true));
        assertThat(session.shareResumeContact()).isFalse();
        assertThat(session.allowAutonomousChanges()).isFalse();
        assertThatThrownBy(() -> chat.start(OWNER, new Start("r1", "v1", null, null, false, true, false, null, true, "outdated")))
                .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_CONTEXT"));
        verify(resumes, never()).getContact(anyString(), anyString());
    }
    @Test void generalScoreUsesVersionedWeightsAndNoFakeMatchingScore() {
        output(List.of()); String id = start(); var report = scoring.score("alice", id, request("q1", null));
        assertThat(report.overall()).isEqualTo(61); assertThat(report.dimensions()).hasSize(4);
        assertThat(report.targetStatus()).isEqualTo("NO_TARGET"); assertThat(report.target()).isNull();
        assertThat(report.baseVersionId()).isEqualTo("v1"); assertThat(report.baseRevision()).isEqualTo("rev1");
        assertThat(report.profileRevision()).isEqualTo("p1"); assertThat(report.contextHash()).hasSize(64);
        assertThat(report.dimensions().stream().mapToInt(ScoreModels.Dimension::weight).sum()).isEqualTo(100);
        assertThat(scoring.score("alice", id, request("q1", null)).id()).isEqualTo(report.id());
        assertThat(scoring.list("alice", id)).hasSize(1); verify(ai, times(1)).complete(anyList());
    }
    @Test void targetCoverageIsComputedFromCoreEvidenceWithDeterministicPartialCredit() {
        output(List.of("FULL", "PARTIAL", "MISSING")); String id = start();
        var target = new JobTarget("t1", "t-rev1", "前端实习", "JD", List.of("前端页面开发", "前端界面维护", "独立项目管理"), List.of("其他加分项"));
        var report = scoring.score("alice", id, request("q1", target));
        assertThat(report.dimensions()).hasSize(5); assertThat(report.dimensions().getLast().score()).isEqualTo(50);
        assertThat(report.overall()).isEqualTo(59); assertThat(report.target().revision()).isEqualTo("t-rev1");
        assertThat(report.targetStatus()).isEqualTo("EVALUATED");
        assertThatThrownBy(() -> scoring.score("alice", id, request("q1", null))).isInstanceOf(CopilotException.class);
    }
    @Test void targetWithoutCoreRequirementsDoesNotInventDenominatorOrMatchScore() {
        output(List.of()); String id = start();
        var report = scoring.score("alice", id, request("q1", new JobTarget("t", "1", "岗位", "JD", List.of(), List.of())));
        assertThat(report.targetStatus()).isEqualTo("NO_CORE_REQUIREMENTS"); assertThat(report.dimensions()).hasSize(4); assertThat(report.overall()).isEqualTo(61);
    }
    @Test void unsupportedNamedSkillCannotReceiveFullCoverageEvenIfModelSaysFull() {
        output(List.of("FULL")); String id = start();
        var report = scoring.score("alice", id, request("q1", new JobTarget("t", "1", "开发", "JD", List.of("熟练 Vue"), List.of())));
        assertThat(report.requirements().getFirst().status()).isEqualTo("UNVERIFIED"); assertThat(report.dimensions().getLast().score()).isZero();
    }
    @ParameterizedTest(name = "{1} / {2}")
    @CsvSource(delimiter = '|', value = {
        "负责前端页面开发。|Developed frontend pages.|Develop frontend pages.|50|FULL",
        "使用 Vue.js 构建页面。|Built pages with Vue.|Experience using Vue.js.|50|FULL",
        "负责前端页面开发。|Developed frontend pages.|Experience using Quarkus.|50|UNVERIFIED",
        "负责前端页面开发。|Used kustomize for frontend testing.|Experience using kustomize.|0|UNVERIFIED",
        "协助前端开发。|Led the development team.|Lead the development team.|0|UNVERIFIED",
        "未使用 Vue。|Did not use Vue.|Experience using Vue.|50|UNVERIFIED",
        "负责前端页面开发。|Reduced latency by 30%.|Reduce latency.|0|UNVERIFIED"
    })
    void translatedEvidenceAndCriticalClaimsAreCheckedInScores(
            String source, String english, String requirement, int expectedEvidenceScore, String expectedStatus) {
        var section = new ResumeSnapshot.Section("s1", "项目", english, List.of("f1"));
        var base = new ResumeSnapshot("r1", "v1", "rev1", "en", "", "", "p1", List.of(section));
        var facts = new ProfileSnapshot("p", "p1", List.of(new ProfileSnapshot.Fact("f1", "PROJECT", source, true)));
        var started = chat.start("alice", new Start(null, null, base, facts, true, true));
        String modelReply = mapper.writeValueAsString(fixture(List.of("FULL"))).replace("负责前端页面开发。", english);
        when(ai.complete(anyList())).thenReturn(mapper.readTree(modelReply));
        var target = new JobTarget("t", "1", "前端", "JD", List.of(requirement), List.of());
        var report = scoring.score("alice", started.id(), request("q1", target));
        assertThat(report.dimensions()).filteredOn(d -> d.code().equals("evidence"))
            .singleElement().extracting(ScoreModels.Dimension::score).isEqualTo(expectedEvidenceScore);
        assertThat(report.requirements().getFirst().status()).isEqualTo(expectedStatus);
    }
    private Start longIdInput() {
        var first = new ResumeSnapshot.Section(UUID.randomUUID().toString(), "开发", "负责前端页面开发。", List.of(UUID.randomUUID().toString()));
        var second = new ResumeSnapshot.Section(UUID.randomUUID().toString(), "测试", "编写接口测试用例。\n记录复现步骤。", List.of(UUID.randomUUID().toString()));
        var base = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "", "", "p1", List.of(first, second));
        var facts = new ProfileSnapshot("p", "p1", List.of(
            new ProfileSnapshot.Fact(first.factIds().getFirst(), "PROJECT", first.content(), true),
            new ProfileSnapshot.Fact(second.factIds().getFirst(), "PROJECT", second.content(), true),
            new ProfileSnapshot.Fact("unused", "PROJECT", "未选入简历的其他经历", true)));
        return new Start(null, null, base, facts, true, true);
    }
    private JsonNode referencedScore(Map<String, ?> citation, String suggestionFact) {
        JsonNode result = mapper.valueToTree(fixture(List.of("FULL")));
        for (String group : List.of("dimensions", "requirements"))
            for (var item : result.path(group)) ((ObjectNode) item).set("evidence", mapper.valueToTree(List.of(citation)));
        var suggestion = (ObjectNode) result.path("suggestions").get(0);
        suggestion.remove("sectionId"); suggestion.remove("factIds");
        suggestion.put("sectionRef", "s1").putArray("factRefs").add(suggestionFact);
        return result;
    }
    private static final JobTarget TEST_TARGET = new JobTarget("t", "1", "测试开发", "JD", List.of("编写接口测试用例"), List.of());

    @Test void shortReferencesRestoreTheExactSavedTextAndKeepEachSectionsOwnFacts() {
        var input = longIdInput();
        String id = chat.start("alice", input).id();
        var first = input.localResume().sections().getFirst();
        var second = input.localResume().sections().getLast();
        when(ai.complete(anyList())).thenReturn(referencedScore(Map.of("quoteRef", "q2", "factRefs", List.of("f2")), "f1"));
        var report = scoring.score("alice", id, request("short", TEST_TARGET));
        var quote = new ScoreModels.Quote(second.sectionId(), "编写接口测试用例。", second.factIds());
        assertThat(report.dimensions().getFirst().evidence()).containsExactly(quote);
        assertThat(report.requirements().getFirst().evidence()).containsExactly(quote);
        assertThat(report.requirements().getFirst().status()).isEqualTo("FULL");
        assertThat(report.suggestions().getFirst().sectionId()).isEqualTo(first.sectionId());
        assertThat(report.suggestions().getFirst().factIds()).isEqualTo(first.factIds());
        ArgumentCaptor<List<Map<String, String>>> messages = ArgumentCaptor.captor();
        verify(ai).complete(messages.capture());
        String payload = messages.getValue().getLast().get("content");
        assertThat(payload).doesNotContain(first.sectionId(), second.sectionId(), first.factIds().getFirst(),
            second.factIds().getFirst(), "未选入简历的其他经历");
        var submitted = mapper.readTree(payload);
        var section = submitted.path("resume").path("sections").get(1);
        assertThat(section.path("sectionRef").asText()).isEqualTo("s2");
        assertThat(section.path("quotes").get(0).path("quoteRef").asText()).isEqualTo("q2");
        assertThat(section.path("quotes").get(0).path("text").asText()).isEqualTo(quote.quote());
        assertThat(submitted.path("confirmedFacts").size()).isEqualTo(2);
    }

    @Test void rejectUnknownMixedOrCrossSectionReferencesWithoutPublishingAnyScore() {
        String id = chat.start("alice", longIdInput()).id();
        for (var invalid : List.of(
                referencedScore(Map.of("quoteRef", "q999", "factRefs", List.of("f2")), "f1"),
                referencedScore(Map.of("quoteRef", "q2", "factRefs", List.of("f1")), "f1"),
                referencedScore(Map.of("quoteRef", "q2", "factRefs", List.of("f2"), "quote", "虚构引文"), "f1"),
                referencedScore(Map.of("quoteRef", "q2", "factRefs", List.of("f2")), "f2"))) {
            doReturn(invalid).when(ai).complete(anyList());
            assertThatThrownBy(() -> scoring.score("alice", id, request(UUID.randomUUID().toString(), TEST_TARGET)))
                .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
        }
        assertThat(scoring.list("alice", id)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"factIds,missing", "factIds,null", "factIds,f1", "factIds,unknown",
                "factRefs,missing", "factRefs,null", "factRefs,f1", "factRefs,unknown"})
    void missingOrUnverifiedReferencesNeverEarnCredit(String field, String variant) {
        String id = start();
        JsonNode reply = field.equals("factRefs") ? referencedScore(Map.of("quoteRef", "q1"), "f1")
            : mapper.valueToTree(fixture(List.of("FULL")));
        for (String group : List.of("dimensions", "requirements")) {
            for (var item : reply.path(group)) {
                var evidence = (ObjectNode) item.path("evidence").get(0);
                switch (variant) {
                    case "missing" -> evidence.remove(field);
                    case "null" -> evidence.putNull(field);
                    default -> evidence.put(field, variant);
                }
            }
        }
        when(ai.complete(anyList())).thenReturn(reply);
        var input = request("legacy", new JobTarget("t", "1", "开发", "JD", List.of("前端页面开发"), List.of()));
        if (variant.equals("unknown")) {
            assertThatThrownBy(() -> scoring.score("alice", id, input))
                .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
            return;
        }
        var report = scoring.score("alice", id, input);
        boolean supported = variant.equals("f1");
        assertThat(report.dimensions().get(2).score()).isEqualTo(supported ? 50 : 0);
        assertThat(report.requirements().getFirst().status()).isEqualTo(supported ? "FULL" : "UNVERIFIED");
        assertThat(report.dimensions().getLast().score()).isEqualTo(supported ? 100 : 0);
    }

    @Test void invalidModelLevelQuoteOrSuggestionNeverBecomesAReport() {
        String id = start(); String raw = mapper.writeValueAsString(fixture(List.of()));
        for (String invalid : List.of(raw.replace("\"level\":4", "\"level\":5"), raw.replace("负责前端页面开发。", "并不存在的原文"), raw.replace("\"sectionId\":\"s1\"", "\"sectionId\":\"unknown\""))) {
            doReturn(mapper.readTree(invalid)).when(ai).complete(anyList());
            assertThatThrownBy(() -> scoring.score("alice", id, request(UUID.randomUUID().toString(), null))).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
        }
        assertThat(scoring.list("alice", id)).isEmpty();
    }
    @Test void failureCanRetrySameRequestAndCannotAccessOtherSessions() {
        String id = start(); doThrow(new CopilotException(504, "AI_TIMEOUT", "超时")).when(ai).complete(anyList());
        assertThatThrownBy(() -> scoring.score("alice", id, request("q1", null))).isInstanceOf(CopilotException.class);
        assertThat(scoring.list("alice", id)).isEmpty(); output(List.of());
        var report = scoring.score("alice", id, request("q1", null));
        assertThatThrownBy(() -> scoring.get("bob", report.id())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> scoring.optimize("bob", report.id(), "s1", new ScoreModels.Handoff("h1"))).isInstanceOf(CopilotException.class);
        chat.delete("alice", id);
        assertThatThrownBy(() -> scoring.get("alice", report.id())).isInstanceOf(CopilotException.class);
    }
    @Test void selectedSuggestionCreatesIndependentDiscussionAndStillRunsFactGuard() {
        output(List.of()); String id = start(); var report = scoring.score("alice", id, request("q1", null));
        var fork = scoring.optimize("alice", report.id(), "s1", new ScoreModels.Handoff("h1"));
        assertThat(fork.id()).isNotEqualTo(id); assertThat(fork.base()).isEqualTo(CopilotWorkflowTest.base());
        assertThat(fork.messages()).hasSize(1); assertThat(fork.messages().getFirst().role()).isEqualTo("user");
        assertThat(fork.messages().getFirst().content()).contains("职责描述可更简洁", "不是事实依据", "不添加未经证实");
        assertThat(fork.scoreOrigin().scoreId()).isEqualTo(report.id()); assertThat(fork.result()).isNull();
        assertThat(chat.get("alice", id).messages()).isEmpty();
        assertThat(scoring.optimize("alice", report.id(), "s1", new ScoreModels.Handoff("h1")).id()).isEqualTo(fork.id());
        var counter = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> mapper.readTree(counter.getAndIncrement() == 0 ?
            "{\"requirements\":[\"优化职责表达\"],\"conflicts\":[],\"edits\":[{\"sectionId\":\"s1\",\"content\":\"使用 Vue 提升效率 30%。\",\"factIds\":[\"f1\"],\"reason\":\"优化\"}]}" :
            "{\"checks\":[{\"sectionId\":\"s1\",\"status\":\"SUPPORTED\",\"reason\":\"核对\",\"evidence\":[{\"factId\":\"f1\",\"quote\":\"负责前端页面开发。\"}]}]}"))
            .when(ai).complete(anyList());
        var ended = chat.finish("alice", fork.id());
        assertThat(ended.result().status()).isEqualTo("BLOCKED"); assertThat(ended.result().proposal().candidate()).isNull();
    }
    @Test void changedModuleTargetOrResumeInvalidatesScoreAndHandoff() {
        var base = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "t1", "tr1", "p1", CopilotWorkflowTest.base().sections());
        when(accounts.currentUser()).thenReturn(new CurrentUser("u1", "a", "USER"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(base); when(profiles.getConfirmedSnapshot("u1")).thenReturn(CopilotWorkflowTest.facts());
        when(jobs.getTarget("t1")).thenReturn(new JobTarget("t1", "tr1", "前端", "JD", List.of("前端页面开发"), List.of()));
        when(jobs.getTargetDetails("t1")).thenAnswer(call -> new com.jobassistant.modules.jobs.api.JobTargetDetails(jobs.getTarget("t1"), "", "", "", "", null));
        output(List.of("FULL")); String id = chat.start("alice", new Start("r1", "v1", null, null, false, true)).id();
        var report = scoring.score("alice", id, request("q1", null));
        var fork = scoring.optimize("alice", report.id(), "s1", new ScoreModels.Handoff("h1"));
        when(jobs.getTarget("t1")).thenReturn(new JobTarget("t1", "tr2", "前端", "JD", List.of("前端页面开发"), List.of()));
        assertThatThrownBy(() -> scoring.get("alice", report.id())).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_SCORE"));
        assertThatThrownBy(() -> scoring.optimize("alice", report.id(), "s1", new ScoreModels.Handoff("h1"))).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> chat.finish("alice", fork.id())).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_SCORE"));
        assertThatThrownBy(() -> scoring.score("alice", id, request("q2", new JobTarget("x", "1", "覆盖", "JD", List.of(), List.of())))).isInstanceOf(CopilotException.class);
    }
    @Test void anAutoAdoptedVersionCanBeScoredAndDiscussedWithoutRewritingItsOriginalConversation() {
        var target = new JobTarget("t1", "tr1", "前端开发", "JD", List.of("前端页面开发"), List.of());
        var details = new JobTargetDetails(target, "示例公司", "", "", "", null);
        var base = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "t1", "tr1", "p1", CopilotWorkflowTest.base().sections());
        when(accounts.currentUser()).thenReturn(new CurrentUser("alice", "student", "USER"));
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(profileWithContacts());
        when(resumes.getCurrentSnapshot("r1")).thenReturn(base);
        when(resumes.getContact("r1", "v1")).thenReturn(new ResumeModels.Contact("", "", VERSION_EMAIL, ""));
        when(jobs.getTarget("t1")).thenReturn(target);
        when(jobs.getTargetDetails("t1")).thenReturn(details);
        String id = chat.start(OWNER, new Start("r1", "v1", null, null, false, true, true, null, true, "rev1")).id();
        output(List.of("FULL"));
        var old = scoring.score(OWNER, id, request("before", null));
        when(ai.complete(anyList())).thenReturn(mapper.readTree("""
            {"gaps":[{"requirement":"前端页面开发","status":"COVERED","factIds":["f1"],"reason":"原文已包含","question":""}]}
            """), mapper.readTree("""
            {"requirements":["润色"],"conflicts":[],"edits":[{"sectionId":"s1","content":"承担前端页面开发工作。","factIds":["f1"],"reason":"润色"}]}
            """), mapper.readTree("""
            {"checks":[{"sectionId":"s1","status":"SUPPORTED","reason":"原文支持","evidence":[{"factId":"f1","quote":"负责前端页面开发。"}]}]}
            """));
        assertThat(chat.analyze(OWNER, id).analysis()).isNotNull();
        when(ai.stream(anyList(), any())).thenReturn(mapper.readTree("""
            {"reply":"润色职责","intent":"EDIT","questions":[]}
            """));
        var ended = chat.streamMessage(OWNER, id, new Message("edit", "帮我润色"), (event, data) -> {});
        assertThat(ended.result().status()).isEqualTo("READY");
        var saved = new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "t1", "tr1", "p1", ended.result().proposal().candidate().sections());
        when(resumes.getCurrentSnapshot("r1")).thenReturn(saved);
        when(resumes.getProposalAdoption("r1", ended.taskId())).thenReturn(
            new ResumeApi.ProposalAdoption("ADOPTED", "r1", "v2", 2, "AI 优化", java.time.Instant.now(), true));
        var history = chat.get(OWNER, id);
        var panel = scoring.panel(OWNER, id);
        assertThat(panel.versionId()).isEqualTo("v2");
        assertThat(panel.revision()).isEqualTo("rev2");
        assertThat(panel.company()).isEqualTo(details.company());
        assertThat(panel.targetTitle()).isEqualTo(target.title());
        assertThat(panel.reports()).isEmpty();
        assertStaleScore(() -> scoring.optimize(OWNER, old.id(), "s1", new ScoreModels.Handoff("old")));

        clearInvocations(ai);
        doReturn(mapper.valueToTree(fixture(List.of("FULL"), "s1", "承担前端页面开发工作。")))
            .when(ai).complete(anyList());
        var report = scoring.score(OWNER, id, new ScoreModels.Request("after", null, true, panel.versionId(), panel.revision()));
        assertThat(report.baseVersionId()).isEqualTo(saved.versionId());
        assertThat(report.baseRevision()).isEqualTo(saved.revision());
        assertThat(scoring.panel(OWNER, id).reports()).containsExactly(report);
        ArgumentCaptor<List<Map<String, String>>> messages = ArgumentCaptor.captor();
        verify(ai).complete(messages.capture());
        assertThat(messages.getValue().getLast().get("content")).contains("承担前端页面开发工作。").doesNotContain(VERSION_EMAIL);
        var fork = scoring.optimize(OWNER, report.id(), "s1", new ScoreModels.Handoff("new"));
        assertThat(fork.base()).isEqualTo(saved);
        assertThat(fork.target()).isEqualTo(details);
        assertThat(fork.analysis()).isNull();
        assertThat(fork.allowAutonomousChanges()).isFalse();
        assertThat(fork.shareResumeContact()).isFalse();
        assertThat(chat.get(OWNER, id)).isEqualTo(history);
        assertThat(history.base()).isEqualTo(base);
    }

    private void assertStaleScore(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_SCORE"));
    }

    @Test void aSavedEditWithinTheSameVersionRequiresNewConsentAndMatchingProfileFacts() {
        String id = startFormal(VERSION_EMAIL);
        var before = scoring.panel(OWNER, id);
        var edited = new ResumeSnapshot("r1", "v1", "rev2", "zh-CN", "", "", "p1", CopilotWorkflowTest.base().sections());
        when(resumes.getCurrentSnapshot("r1")).thenReturn(edited);
        assertStaleScore(() -> scoring.score(OWNER, id, new ScoreModels.Request("old", null, true, before.versionId(), before.revision())));
        assertStaleScore(() -> scoring.score(OWNER, id, request("legacy", null)));
        assertStaleScore(() -> scoring.score(OWNER, id, new ScoreModels.Request("wrong-version", null, true, "v0", "rev2")));
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(new ProfileSnapshot("p", "p2", profileWithContacts().facts()));
        assertStaleScore(() -> scoring.panel(OWNER, id));
        assertStaleScore(() -> scoring.score(OWNER, id, new ScoreModels.Request("facts", null, true, "v1", "rev2")));
        verify(ai, never()).complete(anyList());
    }

    @Test void savingWhileTheModelIsScoringPreventsPublishingItsResult() {
        String id = startFormal(VERSION_EMAIL);
        var latest = new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "", "", "p1", CopilotWorkflowTest.base().sections());
        doAnswer(call -> {
            when(resumes.getCurrentSnapshot("r1")).thenReturn(latest);
            return mapper.valueToTree(fixture(List.of()));
        }).when(ai).complete(anyList());
        assertStaleScore(() -> scoring.score(OWNER, id, new ScoreModels.Request("race", null, true, "v1", "rev1")));
        verify(ai).complete(anyList());
        assertThat(scoring.panel(OWNER, id).reports()).isEmpty();
    }

    @Test void currentScoresRemainListableAfterTheSameConversationRebindsItsFacts() {
        var sections = CopilotWorkflowTest.base().sections();
        var oldBase = new ResumeSnapshot("r1", "v1", "rev1", "zh-CN", "", "", "1", sections);
        var oldFacts = new ProfileSnapshot("p", "1", CopilotWorkflowTest.facts().facts());
        when(accounts.currentUser()).thenReturn(new CurrentUser("alice", "student", "USER"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(oldBase);
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(oldFacts);
        var conversation = chat.start(OWNER, new Start("r1", "v1", null, null, false, true));
        output(List.of());
        var oldReport = scoring.score(OWNER, conversation.id(), request("score-old", null));
        when(ai.stream(anyList(), any())).thenReturn(mapper.readTree("""
            {"reply":"请补充项目内容","intent":"CLARIFY","questions":[{"prompt":"补充了什么？","kind":"FACT","options":[]}]}
            """));
        var question = chat.streamMessage(OWNER, conversation.id(), new Message("ask", "补充事实"), (e, d) -> {}).questions().getFirst();
        var newFacts = new ProfileSnapshot("p", "2", List.of(oldFacts.facts().getFirst(), new ProfileSnapshot.Fact("f2", "PROJECT", "负责联调", true)));
        var newBase = new ResumeSnapshot("r1", "v2", "rev2", "zh-CN", "", "", "2", sections);
        var empty = ProfileDocument.empty();
        var details = new ConfirmedProfile("p", "2", empty.basics(), List.of(), empty.preferences(), null);
        when(profiles.supplementAnswers(eq("alice"), eq("p"), eq(1L), anyList())).thenReturn(new ProfileAnswerSync.Result(newFacts, details, List.of("f2")));
        when(resumes.refreshAnswerFacts(eq(oldBase), eq("2"), anyString())).thenReturn(newBase);
        chat.syncAnswers(OWNER, conversation.id(), new AnswerSyncRequest(List.of(new Answer(question.id(), question.prompt(), "负责联调", null)), true, "sync"));
        when(resumes.getCurrentSnapshot("r1")).thenReturn(newBase);
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(newFacts);
        assertThat(scoring.list(OWNER, conversation.id())).isEmpty();
        var current = scoring.score(OWNER, conversation.id(), request("score-new", null));
        assertThat(scoring.list(OWNER, conversation.id())).containsExactly(current);
        assertThat(scoring.get(OWNER, current.id())).isEqualTo(current);
        assertThatThrownBy(() -> scoring.get(OWNER, oldReport.id())).isInstanceOfSatisfying(CopilotException.class,
            e -> assertThat(e.code()).isEqualTo("STALE_SCORE"));
        assertThatThrownBy(() -> scoring.optimize(OWNER, oldReport.id(), "s1", new ScoreModels.Handoff("old")))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("STALE_SCORE"));
        verify(ai, times(2)).complete(anyList());
    }
    @Test void concurrentScoringUsesOneProviderCallAndKeepsConversationUntouched() throws Exception {
        String id = start(); var entered = new java.util.concurrent.CountDownLatch(1); var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> { entered.countDown(); release.await(4, java.util.concurrent.TimeUnit.SECONDS); return mapper.valueToTree(fixture(List.of())); }).when(ai).complete(anyList());
        var future = java.util.concurrent.CompletableFuture.supplyAsync(() -> scoring.score("alice", id, request("q1", null)));
        try {
            assertThat(entered.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> scoring.score("alice", id, request("q1", null))).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("SCORE_RUNNING"));
            release.countDown(); assertThat(future.get(5, java.util.concurrent.TimeUnit.SECONDS).overall()).isEqualTo(61);
            assertThat(chat.get("alice", id).messages()).isEmpty(); verify(ai, times(1)).complete(anyList());
        } finally { release.countDown(); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"waiting-for-lock", "after-reservation", "retry-after-reservation"})
    void reboundConversationNeverSendsTheOldScoringPayload(String whenRebound) {
        String id = start();
        var old = chat.scoringContext("alice", id);
        var base = old.base();
        var updated = new ResumeSnapshot(base.resumeId(), "new-version", "new-revision", base.language(),
            base.targetId(), base.targetRevision(), "new-facts", base.sections());
        var fresh = new ChatService.ScoringContext(updated, new ProfileSnapshot("p", "new-facts", old.facts().facts()), old.source(), old.expiresAt());
        var current = new java.util.concurrent.atomic.AtomicReference<>(old);
        var conversations = spy(chat);
        doAnswer(call -> current.get()).when(conversations).scoringContext("alice", id);
        var service = new ScoringService(conversations, ai, jobs, mapper);
        if (whenRebound.startsWith("retry")) {
            doThrow(DeepSeekClient.invalid()).when(ai).complete(anyList());
            assertThatThrownBy(() -> service.score("alice", id, request("req", null))).isInstanceOf(CopilotException.class);
            clearInvocations(ai);
        }
        output(List.of());
        var guard = mock(AiToolsAccountAccess.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "publication", guard);
        when(guard.publish(eq("alice"), any())).thenAnswer(invocation -> {
            var work = invocation.getArgument(1, java.util.function.Supplier.class);
            if ("waiting-for-lock".equals(whenRebound)) current.set(fresh);
            Object result = work.get();
            current.set(fresh);
            return result;
        });
        assertThatThrownBy(() -> service.score("alice", id, request("req", null))).isInstanceOfSatisfying(CopilotException.class,
            failure -> assertThat(failure.code()).isEqualTo("STALE_SCORE"));
        verify(ai, never()).complete(anyList());
        if ("waiting-for-lock".equals(whenRebound)) assertThat(chat.storage().list(CopilotStore.Kind.SCORE, "alice", id)).isEmpty();
    }
}
