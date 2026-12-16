package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.repository.MysqlCopilotStore;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.profile.api.ProfileDocument;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Run with -Dtest=AnswerSyncMysqlIT and AITOOLS_TEST_MYSQL_{URL,USER,PASSWORD} for a disposable schema. */
@SpringBootTest(properties = {"account.deletion.worker-enabled=false", "aitools.deepseek.api-key="})
@AutoConfigureMockMvc
@ActiveProfiles("mysql")
@EnabledIfEnvironmentVariable(named = "AITOOLS_TEST_MYSQL_URL", matches = ".+")
class AnswerSyncMysqlIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean DeepSeekClient ai;
    @MockitoSpyBean MysqlCopilotStore store;
    @MockitoSpyBean AiToolsAccountAccess access;
    MockHttpSession session;
    String conversationPath, resumePath, syncBody;
    static final String QUESTION = "项目交付了什么？";
    static final String ANSWER = "完成了测试报告。";

    @DynamicPropertySource
    static void testDatabase(DynamicPropertyRegistry properties) {
        String url = System.getenv("AITOOLS_TEST_MYSQL_URL");
        assertThat(url).as("Only the disposable Agent QA schema may be used for this test")
            .matches("jdbc:mysql://127\\.0\\.0\\.1:\\d+/jha_agent_qa(?:_[a-zA-Z0-9_]+)?(?:\\?.*)?");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> System.getenv("AITOOLS_TEST_MYSQL_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("AITOOLS_TEST_MYSQL_PASSWORD"));
    }

    @BeforeEach void startFormalConversation() throws Exception {
        assertThat(jdbc.queryForList("""
            SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE()
            AND table_name IN ('profile_document','profile_document_history','resume_document','aitools_document')
            """, String.class)).hasSize(4).containsOnly("InnoDB");
        session = AccountTestLogin.register(mvc);
        var empty = ProfileDocument.empty();
        var fact = new ProfileDocument.Experience("f1", ProfileDocument.Module.PROJECT, "", "测试项目", "", "", "",
            "设计测试用例。", true, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, ""));
        var profile = new ProfileDocument(empty.profileId(), 0, empty.basics(), List.of(fact), empty.preferences(), List.of());
        data(put("/api/profile").contentType("application/json").content(json(Map.of("expectedRevision", 0, "document", profile))).with(csrf()));
        var resume = data(postJson("/api/resume", json(Map.of("name", "集成测试简历", "language", "zh-CN", "requestId", "create", "factIds", List.of("f1")))));
        resumePath = "/api/resume/" + resume.path("id").asText();
        var created = data(postJson("/api/ai-tools/copilot/conversations", json(Map.of("resumeId", resume.path("id").asText(),
            "versionId", resume.path("currentVersionId").asText(), "externalProcessingConsent", true))));
        conversationPath = "/api/ai-tools/copilot/conversations/" + created.path("id").asText();
        when(ai.stream(anyList(), any())).thenReturn(mapper.valueToTree(Map.of("reply", "请补充交付结果。", "intent", "CLARIFY",
            "questions", List.of(Map.of("prompt", QUESTION, "options", List.of(), "kind", "FACT")))));
        mvc.perform(postJson(conversationPath + "/messages/stream", json(Map.of("requestId", "ask", "content", "补上交付情况")))
            .session(session)).andExpect(status().isOk());
        String questionId = data(get(conversationPath)).path("questions").get(0).path("id").asText();
        syncBody = json(Map.of("requestId", "submit", "allowProfileSync", true, "answers",
            List.of(Map.of("id", questionId, "question", QUESTION, "answer", ANSWER))));
    }

    private String json(Object object) { return mapper.writeValueAsString(object); }
    private MockHttpServletRequestBuilder postJson(String path, String body) {
        return post(path).with(csrf()).contentType("application/json").content(body);
    }
    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        return data(request, session);
    }
    private JsonNode data(MockHttpServletRequestBuilder request, MockHttpSession user) throws Exception {
        var result = mvc.perform(request.session(user)).andExpect(status().isOk()).andReturn().getResponse();
        return mapper.readTree(result.getContentAsByteArray()).required("data");
    }
    private JsonNode sync(MockHttpSession user) throws Exception {
        return data(postJson(conversationPath + "/answers/sync", syncBody), user);
    }
    private record State(JsonNode profile, JsonNode resume, JsonNode conversation) {}
    private State readAll() throws Exception {
        return new State(data(get("/api/profile")), data(get(resumePath)), data(get(conversationPath)));
    }
    private void assertCommittedOnce(JsonNode reply) throws Exception {
        var saved = readAll();
        assertThat(saved.profile().path("revision").asLong()).isEqualTo(2);
        assertThat(saved.profile().path("experiences").size()).isEqualTo(2);
        assertThat(saved.profile().path("experiences").get(1).path("originalText").asText()).isEqualTo(ANSWER);
        assertThat(saved.resume().path("versions").size()).isEqualTo(2);
        assertThat(saved.conversation().path("questions").size()).isZero();
        assertThat(saved.conversation().path("base").path("profileRevision").asText()).isEqualTo("2");
        assertThat(saved.conversation().path("base").path("versionId")).isEqualTo(saved.resume().path("currentVersionId"));
        assertThat(reply.path("base")).isEqualTo(saved.conversation().path("base"));
    }

    @Test void resumeConflictRollsBackTheAlreadyWrittenProfileAnswer() throws Exception {
        var initial = data(get(resumePath));
        data(postJson(resumePath + "/restore", json(Map.of("versionId", initial.path("currentVersionId").asText(),
            "requestId", "restore", "baseRevision", initial.path("revision").asLong()))));
        var before = readAll();
        mvc.perform(postJson(conversationPath + "/answers/sync", syncBody).session(session)).andExpect(status().isConflict());
        assertThat(readAll()).isEqualTo(before);
        mvc.perform(get("/api/profile/snapshots/2").session(session)).andExpect(status().isNotFound());
    }

    @Test void conversationWriteFailureRollsBackAllThreeWritesAndAllowsRetry() throws Exception {
        var before = readAll();
        doAnswer(call -> {
            call.callRealMethod();  // Fail after E has written, with B and D already staged.
            throw new CopilotException(503, "TEST_COMMIT_FAILURE", "模拟会话提交失败");
        }).when(store).save(any());
        mvc.perform(postJson(conversationPath + "/answers/sync", syncBody).session(session))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("TEST_COMMIT_FAILURE"));
        assertThat(readAll()).isEqualTo(before);
        mvc.perform(get("/api/profile/snapshots/2").session(session)).andExpect(status().isNotFound());
        doCallRealMethod().when(store).save(any());
        assertCommittedOnce(sync(session));
    }

    @Test void overlappingIdenticalSubmissionsAndLostResponseReplayCommitOnce() throws Exception {
        var secondSession = AccountTestLogin.loginAgain(mvc, session);
        var atConversationWrite = new CountDownLatch(1);
        var secondAtTransaction = new CountDownLatch(1);
        var secondThread = new AtomicReference<Thread>();
        clearInvocations(store);
        doAnswer(call -> {
            if (Thread.currentThread() == secondThread.get()) secondAtTransaction.countDown();
            return call.callRealMethod();
        }).when(access).publish(anyString(), any());
        doAnswer(call -> {
            atConversationWrite.countDown();
            assertThat(secondAtTransaction.await(10, TimeUnit.SECONDS)).isTrue();
            return call.callRealMethod();
        }).when(store).save(any());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> sync(session));
            assertThat(atConversationWrite.await(10, TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> { secondThread.set(Thread.currentThread()); return sync(secondSession); });
            var result = first.get(15, TimeUnit.SECONDS);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(result);
            assertCommittedOnce(result);
            var persisted = readAll();
            // A newly authenticated client repeats the request after losing the first response.
            assertThat(sync(AccountTestLogin.loginAgain(mvc, session))).isEqualTo(result);
            assertThat(readAll()).isEqualTo(persisted);
            mvc.perform(postJson(conversationPath + "/answers/sync", syncBody.replace(ANSWER, "不同的交付说明。")).session(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANSWER_REQUEST_CONFLICT"));
            assertThat(readAll()).isEqualTo(persisted);
            verify(store, times(1)).save(any());
        }
    }
}
