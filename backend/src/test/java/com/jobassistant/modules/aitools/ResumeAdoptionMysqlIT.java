package com.jobassistant.modules.aitools;

import com.jobassistant.modules.account.api.orchestration.BackgroundResumeAdoption;
import com.jobassistant.modules.aitools.repository.CopilotStore;
import com.jobassistant.modules.aitools.repository.ResumeAdoptionQueue;
import com.jobassistant.modules.aitools.service.DeepSeekClient;
import com.jobassistant.modules.aitools.service.ResumeAdoptionWorker;
import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.shared.error.ModuleApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Use -Dtest=ResumeAdoptionMysqlIT with an isolated jha_agent_qa_adoption schema. */
@SpringBootTest(properties = {"account.deletion.worker-enabled=false", "aitools.adoption.worker-enabled=false", "aitools.deepseek.api-key="})
@AutoConfigureMockMvc
@ActiveProfiles("mysql")
@EnabledIfEnvironmentVariable(named = "AITOOLS_TEST_MYSQL_URL", matches = ".+/jha_agent_qa_adoption(?:_[a-zA-Z0-9_]+)?(?:\\?.*)?")
class ResumeAdoptionMysqlIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired PlatformTransactionManager transactions;
    @Autowired CopilotStore documents;
    @Autowired ResumeAdoptionQueue queue;
    @Autowired BackgroundResumeAdoption publication;
    @Autowired ResumeAdoptionWorker worker;
    @MockitoBean DeepSeekClient ai;
    MockHttpSession session;
    String owner, resumeId, versionId, conversationId, taskId;
    JsonNode audit;
    static final String CONVERSATIONS = "/api/ai-tools/copilot/conversations";
    static final String ORIGINAL = "负责前端页面开发。";
    static final String REVISED = "承担前端页面开发工作。";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("AITOOLS_TEST_MYSQL_URL");
        assertThat(url).matches("jdbc:mysql://127\\.0\\.0\\.1:\\d+/jha_agent_qa_adoption(?:_[a-zA-Z0-9_]+)?(?:\\?.*)?");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> System.getenv("AITOOLS_TEST_MYSQL_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("AITOOLS_TEST_MYSQL_PASSWORD"));
    }

    @BeforeEach void createResume() throws Exception {
        assertThat(jdbc.queryForObject("SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='aitools_resume_adoption'", String.class))
            .isEqualTo("InnoDB");
        session = AccountTestLogin.register(mvc);
        owner = data(get("/api/account/me"), session).path("user").required("userId").asText();
        var empty = ProfileDocument.empty();
        var fact = new ProfileDocument.Experience("f1", ProfileDocument.Module.PROJECT, "", "项目", "", "", "",
            ORIGINAL, true, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, ""));
        var profile = new ProfileDocument(empty.profileId(), 0, empty.basics(), List.of(fact), empty.preferences(), List.of());
        data(put("/api/profile").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(Map.of("expectedRevision", 0, "document", profile))), session);
        var resume = data(postJson("/api/resume", Map.of("name", "后台采纳测试", "language", "zh-CN", "requestId", "create", "factIds", List.of("f1"))), session);
        resumeId = resume.required("id").asText();
        versionId = resume.required("currentVersionId").asText();
    }
    @AfterEach void cleanOwnJob() {
        if (conversationId != null)
            jdbc.update("DELETE FROM aitools_document WHERE id=? AND owner_id=? AND kind='CONVERSATION'", conversationId, "USER:" + owner);
    }
    private MockHttpServletRequestBuilder postJson(String path, Object body) {
        return post(path).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(body));
    }
    private JsonNode data(MockHttpServletRequestBuilder request, MockHttpSession user) throws Exception {
        byte[] bytes = mvc.perform(request.session(user)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return mapper.readTree(bytes).required("data");
    }
    private JsonNode createCandidate(Boolean automatic) throws Exception {
        var input = new LinkedHashMap<String, Object>();
        input.put("resumeId", resumeId);
        input.put("versionId", versionId);
        input.put("externalProcessingConsent", true);
        if (automatic != null) input.put("allowAutonomousChanges", automatic);
        var created = data(postJson(CONVERSATIONS, input), session);
        conversationId = created.required("id").asText();
        String section = created.required("base").required("sections").get(0).required("sectionId").asText();
        var edit = mapper.valueToTree(Map.of("requirements", List.of("润色表达"), "conflicts", List.of(),
            "edits", List.of(Map.of("sectionId", section, "content", REVISED, "factIds", List.of("f1"), "reason", "表达精简"))));
        audit = mapper.valueToTree(Map.of("checks", List.of(Map.of("sectionId", section, "status", "SUPPORTED",
            "reason", "原文支持", "evidence", List.of(Map.of("factId", "f1", "quote", ORIGINAL))))));
        when(ai.stream(anyList(), any())).thenReturn(mapper.valueToTree(Map.of("reply", "将仅调整表达。", "intent", "EDIT", "questions", List.of())));
        when(ai.complete(anyList())).thenReturn(edit, audit);
        String response = mvc.perform(postJson(CONVERSATIONS + "/" + conversationId + "/messages/stream",
            Map.of("requestId", "edit", "content", "请润色已有表述。")).session(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String done = response.lines().filter(line -> line.startsWith("data: ")).reduce((first, last) -> last).orElseThrow();
        var result = mapper.readTree(done.substring("data: ".length()));
        assertThat(result.path("result").path("status").asText()).as("stream completion: %s", response).isEqualTo("READY");
        taskId = result.required("taskId").asText();
        return result;
    }
    private ResumeAdoptionWorker restartedWorker() {
        return new ResumeAdoptionWorker(new ResumeAdoptionQueue(jdbc, clock), publication, false);
    }
    private void expireClaim() {
        assertThat(jdbc.update("UPDATE aitools_resume_adoption SET available_at=? WHERE conversation_id=? AND state='RUNNING'",
            java.sql.Timestamp.from(clock.instant().minusSeconds(1)), conversationId)).isOne();
    }
    private void assertSinglePublication() throws Exception {
        var resume = data(get("/api/resume/" + resumeId), session);
        var versions = resume.required("versions");
        assertThat(versions.size()).isEqualTo(2);
        assertThat(versions.get(0).required("id").asText()).isEqualTo(versionId);
        assertThat(versions.get(0).path("snapshot").path("sections").get(0).path("content").asText()).isEqualTo(ORIGINAL);
        assertThat(versions.get(1).path("snapshot").path("sections").get(0).path("content").asText()).isEqualTo(REVISED);
        assertThat(versions.get(1).path("taskId").asText()).isEqualTo(taskId);
        assertThat(versions.get(1).required("id")).isEqualTo(resume.required("currentVersionId"));
        var reopened = data(get(CONVERSATIONS + "/" + conversationId), session);
        assertThat(reopened.path("adoption").path("status").asText()).isEqualTo("ADOPTED");
        assertThat(reopened.path("adoption").required("versionId")).isEqualTo(resume.required("currentVersionId"));
        assertThat(reopened.path("autoAdoption").path("state").asText()).isEqualTo("DONE");
    }

    @Test void scoreThePublishedVersionFromTheOriginalConversation() throws Exception {
        createCandidate(true);
        try (var thread = Executors.newSingleThreadExecutor()) {
            assertThat(thread.submit(worker::runOnce).get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertSinglePublication();
        String path = CONVERSATIONS + "/" + conversationId;
        var panel = data(get(path + "/score-panel"), session);
        var current = data(get("/api/resume/" + resumeId), session).required("currentVersionId");
        assertThat(panel.required("versionId")).isEqualTo(current);
        var sectionId = panel.required("sections").get(0).required("sectionId").asText();
        doReturn(mapper.valueToTree(ScoringServiceTest.fixture(List.of(), sectionId, REVISED))).when(ai).complete(anyList());
        var report = data(postJson(path + "/scores", Map.of("requestId", "score-saved", "externalProcessingConsent", true,
            "expectedVersionId", current, "expectedRevision", panel.required("revision"))), session);
        assertThat(report.required("baseVersionId")).isEqualTo(current);
        assertThat(data(get(path + "/score-panel"), session).required("reports").get(0)).isEqualTo(report);
        var fork = data(postJson("/api/ai-tools/copilot/scores/" + report.required("id").asText()
            + "/suggestions/s1/conversation", Map.of("requestId", "discuss-saved")), session);
        assertThat(fork.required("base").required("versionId")).isEqualTo(current);
        assertThat(data(get(path), session).required("base").required("versionId").asText()).isEqualTo(versionId);
    }

    @Test void concurrentWorkersPublishOnceWithoutAnOpenPage() throws Exception {
        assertThat(createCandidate(true).path("autoAdoption").path("state").asText()).isEqualTo("PENDING");
        var entered = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertThat(proceed.await(10, TimeUnit.SECONDS)).isTrue();
            return audit;
        }).when(ai).complete(anyList());
        var other = restartedWorker();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(worker::runOnce);
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(pool.submit(other::runOnce).get(5, TimeUnit.SECONDS)).isFalse();
            } finally { proceed.countDown(); }
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(pool.submit(other::runOnce).get(5, TimeUnit.SECONDS)).isFalse();
        } finally { other.stop(); }
        assertSinglePublication();
        verify(ai, times(3)).complete(anyList());
    }

    @Test void restartedWorkerRecoversAnExpiredLeaseWithoutRepeatingAnAlreadyCommittedPublication() throws Exception {
        createCandidate(true);
        var abandoned = queue.claim().orElseThrow();
        assertThat(abandoned.conversationId()).isEqualTo(conversationId);
        var restarted = restartedWorker();
        try (var thread = Executors.newSingleThreadExecutor()) {
            // The old process committed D's save and stopped before it acknowledged the E queue row.
            thread.submit(() -> publication.confirm(owner, resumeId, taskId)).get(10, TimeUnit.SECONDS);
            assertThat(queue.status(conversationId, "USER:" + owner).state()).isEqualTo("RUNNING");
            assertThat(thread.submit(restarted::runOnce).get(5, TimeUnit.SECONDS)).isFalse();
            expireClaim();
            assertThat(thread.submit(restarted::runOnce).get(10, TimeUnit.SECONDS)).isTrue();
            queue.finish(abandoned, "FAILED", "旧工作进程晚到的回执");
        } finally { restarted.stop(); }
        assertSinglePublication();
        verify(ai, times(3)).complete(anyList());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void missingOrDeclinedConsentNeverQueuesTheCandidateOrAllowsBackgroundPublication(Boolean consent) throws Exception {
        var candidate = createCandidate(consent);
        assertThat(candidate.path("allowAutonomousChanges").asBoolean()).isFalse();
        assertThat(queue.status(conversationId, "USER:" + owner)).isNull();
        try (var thread = Executors.newSingleThreadExecutor()) {
            assertThat(thread.submit(worker::runOnce).get(5, TimeUnit.SECONDS)).isFalse();
            var refused = thread.submit(() -> publication.confirm(owner, resumeId, taskId));
            assertThatThrownBy(() -> refused.get(5, TimeUnit.SECONDS)).cause().isInstanceOfSatisfying(ModuleApiException.class,
                error -> assertThat(error.errorCode()).isEqualTo("AUTO_ADOPTION_NOT_AUTHORIZED"));
        }
        assertThat(data(get("/api/resume/" + resumeId), session).required("versions").size()).isOne();
        verify(ai, times(2)).complete(anyList());
    }

    @Test void finalFactRejectionStopsBackgroundRetriesAndKeepsTheOriginalVersion() throws Exception {
        createCandidate(true);
        var rejected = (tools.jackson.databind.node.ObjectNode) audit.deepCopy();
        ((tools.jackson.databind.node.ObjectNode) rejected.path("checks").get(0)).put("status", "UNSUPPORTED");
        doReturn(rejected).when(ai).complete(anyList());
        try (var thread = Executors.newSingleThreadExecutor()) {
            assertThat(thread.submit(worker::runOnce).get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(thread.submit(worker::runOnce).get(5, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(data(get("/api/resume/" + resumeId), session).required("versions").size()).isOne();
        var reopened = data(get(CONVERSATIONS + "/" + conversationId), session);
        assertThat(reopened.path("autoAdoption").path("state").asText()).isEqualTo("FAILED");
        assertThat(reopened.path("autoAdoption").path("message").asText()).isNotBlank();
        assertThat(reopened.path("adoption").path("status").asText()).isEqualTo("NOT_ADOPTED");
        verify(ai, times(3)).complete(anyList());
    }

    @Test void backgroundPublicationCannotUseAnotherAccountsTaskOrLeakItsIdentity() throws Exception {
        createCandidate(true);
        var otherUser = AccountTestLogin.register(mvc);
        String otherId = data(get("/api/account/me"), otherUser).path("user").required("userId").asText();
        try (var thread = Executors.newSingleThreadExecutor()) {
            var refused = thread.submit(() -> publication.confirm(otherId, resumeId, taskId));
            assertThatThrownBy(() -> refused.get(5, TimeUnit.SECONDS)).cause().isInstanceOfSatisfying(ModuleApiException.class,
                error -> assertThat(error.httpStatus()).isEqualTo(404));
            assertThat(thread.submit(worker::runOnce).get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertSinglePublication();
    }

    private CopilotStore.Entry legacyCandidate(boolean consent, long remainingSeconds) {
        String id = UUID.randomUUID().toString(), task = UUID.randomUUID().toString();
        var payload = Map.of("accountId", owner, "source", "MODULE_SNAPSHOT", "state", "ENDED", "allowAutonomousChanges", consent,
            "base", Map.of("resumeId", resumeId), "result", Map.of("status", "READY"));
        var now = clock.instant();
        return documents.save(new CopilotStore.Entry(CopilotStore.Kind.CONVERSATION, id, "USER:" + owner, null, task, null,
            0, mapper.writeValueAsString(payload), now.minusSeconds(3600), now.plusSeconds(remainingSeconds)));
    }

    @Test void migrationImmediatelyRestoresAuthorizedLegacyWorkWithADatabaseEightHoursAhead() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            String originalZone = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
            jdbc.execute("SET SESSION time_zone='+08:00'");
            try {
                var nearExpiry = legacyCandidate(true, 600);
                var previouslyDelayed = legacyCandidate(true, 86400);
                var expired = legacyCandidate(true, -60);
                var manual = legacyCandidate(false, 86400);
                queue.enqueue(previouslyDelayed.id(), previouslyDelayed.owner(), resumeId, previouslyDelayed.taskId());
                jdbc.update("UPDATE aitools_resume_adoption SET available_at=CURRENT_TIMESTAMP(6) WHERE conversation_id=?", previouslyDelayed.id());
                jdbc.execute((ConnectionCallback<Void>) connection -> {
                    var migration = new ClassPathResource("db/migration/aitools/V202611251131005__align_legacy_adoption_time.sql");
                    ScriptUtils.executeSqlScript(connection, migration);
                    return null;
                });
                assertThat(queue.status(expired.id(), expired.owner())).isNull();
                assertThat(queue.status(manual.id(), manual.owner())).isNull();
                var mine = new HashSet<String>();
                while (mine.size() < 2) {
                    var claim = queue.claim();
                    if (claim.isEmpty()) break;
                    if (claim.get().owner().equals(nearExpiry.owner())) mine.add(claim.get().conversationId());
                }
                assertThat(mine).containsExactlyInAnyOrder(nearExpiry.id(), previouslyDelayed.id());
            } finally {
                jdbc.update("SET SESSION time_zone=?", originalZone);
            }
        });
    }
}
