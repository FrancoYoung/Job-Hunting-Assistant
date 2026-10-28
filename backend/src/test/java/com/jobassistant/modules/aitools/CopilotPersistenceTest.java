package com.jobassistant.modules.aitools;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.api.ScoreModels;
import com.jobassistant.modules.aitools.domain.CopilotState.Session;
import com.jobassistant.modules.aitools.repository.*;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.resume.api.ResumeApi;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;
import static com.jobassistant.modules.aitools.repository.CopilotStore.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Isolated provider fixtures test storage/orchestration; never a production AI fallback. */
class CopilotPersistenceTest {
    final ObjectMapper mapper = new ObjectMapper();
    final DeepSeekClient ai = mock(DeepSeekClient.class);
    final AccountApi accounts = mock(AccountApi.class);
    final JobsApi jobs = mock(JobsApi.class);
    final ProfileApi profiles = mock(ProfileApi.class);
    final ResumeApi resumes = mock(ResumeApi.class);
    final String owner = "USER:" + UUID.randomUUID();
    JdbcTemplate jdbc;
    MysqlCopilotStore store;
    AiToolsAccountAccess publication;
    ChatService chat;
    ScoringService scoring;

    @BeforeEach void database() throws Exception {
        String mysql = System.getenv("AITOOLS_TEST_MYSQL_URL");
        var ds = mysql == null || mysql.isBlank()
            ? new DriverManagerDataSource("jdbc:h2:mem:e_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "")
            : new DriverManagerDataSource(mysql, System.getenv("AITOOLS_TEST_MYSQL_USER"), System.getenv("AITOOLS_TEST_MYSQL_PASSWORD"));
        if (mysql == null || mysql.isBlank()) {
            try (var connection = ds.getConnection()) {
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/aitools/V202610281430005__persist_copilot_documents.sql"));
            }
        }
        jdbc = new JdbcTemplate(ds); store = new MysqlCopilotStore(jdbc);
        var guard = mock(AccountWriteGuard.class);
        doAnswer(call -> { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); return null; })
            .when(guard).requireActiveUserForWrite(anyString());
        var beans = new StaticListableBeanFactory(Map.of("tx", new DataSourceTransactionManager(ds)));
        publication = new AiToolsAccountAccess(accounts, guard, beans.getBeanProvider(PlatformTransactionManager.class));
        when(ai.model()).thenReturn("fixture-only"); restart(ai);
    }
    @AfterEach void cleanupOnlyThisTestsRows() {
        if (jdbc != null) jdbc.update("DELETE FROM aitools_document WHERE owner_id=?", owner);
    }
    void restart(DeepSeekClient provider) {
        // New store and service objects read only the database; no previous Java map can survive.
        chat = new ChatService(provider, new FactCheckService(provider, mapper), mapper, resumes, profiles, accounts, jobs);
        chat.setStore(new MysqlCopilotStore(jdbc)); ReflectionTestUtils.setField(chat, "publication", publication);
        scoring = new ScoringService(chat, provider, jobs, mapper); ReflectionTestUtils.setField(scoring, "publication", publication);
    }
    void replies(String... replies) {
        var index = new AtomicInteger();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return mapper.readTree(replies[index.getAndIncrement()]);
        }).when(ai).complete(anyList());
    }
    String edit() { return """
        {"requirements":["润色职责"],"conflicts":[],"edits":[{"sectionId":"s1","content":"承担前端页面开发工作。","factIds":["f1"],"reason":"表达精简"}]}
        """; }
    String audit() { return """
        {"checks":[{"sectionId":"s1","status":"SUPPORTED","reason":"依据原文","evidence":[{"factId":"f1","quote":"负责前端页面开发。"}]}]}
        """; }
    ScoreModels.Request request() { return new ScoreModels.Request("score-once", null, true); }
    int count() { return jdbc.queryForObject("SELECT COUNT(*) FROM aitools_document WHERE owner_id=?", Integer.class, owner); }

    @Test void completeHistoryScoresCandidatesAndHandoffIdempotencySurviveReconstruction() {
        replies("{\"reply\":\"仅精简已有职责。\"}", mapper.writeValueAsString(ScoringServiceTest.fixture(List.of())), edit(), audit());
        var first = chat.start(owner, CopilotWorkflowTest.input());
        chat.message(owner, first.id(), new Message("message-once", "润色已有职责"));
        var report = scoring.score(owner, first.id(), request());
        var completed = chat.finish(owner, first.id());
        restart(ai);
        assertThat(chat.get(owner, first.id())).isEqualTo(completed);
        assertThat(chat.proposal(owner, completed.taskId())).isEqualTo(completed.result().proposal());
        assertThat(scoring.get(owner, report.id())).isEqualTo(report);
        assertThat(scoring.score(owner, first.id(), request())).isEqualTo(report);
        assertThat(chat.message(owner, first.id(), new Message("message-once", "润色已有职责")).messages()).hasSize(2);
        assertThat(chat.finish(owner, first.id())).isEqualTo(completed);
        assertThat(scoring.list(owner, first.id())).containsExactly(report);
        assertThat(chat.list(owner)).hasSize(1);
        assertThat(chat.list("USER:bob")).isEmpty();
        assertThatThrownBy(() -> chat.get("USER:bob", first.id())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> scoring.get("USER:bob", report.id())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> chat.proposal("USER:bob", completed.taskId())).isInstanceOf(CopilotException.class);
        var fork = scoring.optimize(owner, report.id(), "s1", new ScoreModels.Handoff("handoff-once"));
        restart(ai);
        assertThat(scoring.optimize(owner, report.id(), "s1", new ScoreModels.Handoff("handoff-once"))).isEqualTo(fork);
        assertThat(chat.get(owner, fork.id()).scoreOrigin().scoreId()).isEqualTo(report.id());
        verify(ai, times(4)).complete(anyList());
        chat.delete(owner, first.id()); restart(ai);
        assertThatThrownBy(() -> chat.get(owner, first.id())).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> scoring.get(owner, report.id())).isInstanceOf(CopilotException.class);
        assertThat(count()).isEqualTo(1); // The independently created optimization conversation remains.
    }

    @Test void emptyKeyFailureAndRequestIdentityPersistWithoutInventedResults() {
        var empty = new DeepSeekClient(mapper, "", "deepseek-flash", "https://api.deepseek.com", 60); restart(empty);
        var c = chat.start(owner, CopilotWorkflowTest.input());
        assertThatThrownBy(() -> chat.message(owner, c.id(), new Message("m1", "润色")))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_NOT_CONFIGURED"));
        assertThatThrownBy(() -> scoring.score(owner, c.id(), request())).isInstanceOf(CopilotException.class);
        restart(empty);
        var restored = chat.get(owner, c.id());
        assertThat(restored.messages()).isEmpty(); assertThat(restored.result()).isNull();
        assertThat(restored.base()).isEqualTo(c.base()); assertThat(restored.errorCode()).isEqualTo("AI_NOT_CONFIGURED");
        assertThat(scoring.list(owner, c.id())).isEmpty();
        assertThatThrownBy(() -> scoring.score(owner, c.id(), request())).isInstanceOf(CopilotException.class);
        assertThat(count()).isEqualTo(2); // One conversation and the same failed scoring request.
    }

    @Test void abandonedLeaseRecoversToRetryableStateWithoutLosingTurnsOrTaskId() {
        replies("{\"reply\":\"可以精简。\"}", edit(), audit());
        var c = chat.start(owner, CopilotWorkflowTest.input()); chat.message(owner, c.id(), new Message("m1", "精简"));
        var entry = store.find(CONVERSATION, owner, c.id()).orElseThrow();
        var data = mapper.readValue(entry.payload(), Session.class);
        data.state = "ENDING"; data.taskId = UUID.randomUUID().toString(); data.leaseUntil = Instant.now().minusSeconds(1);
        store.save(new CopilotStore.Entry(entry.kind(), entry.id(), owner, null, data.taskId, null, entry.revision(), mapper.writeValueAsString(data), entry.createdAt(), entry.expiresAt()));
        restart(ai);
        var recovered = chat.get(owner, c.id());
        assertThat(recovered.state()).isEqualTo("END_FAILED"); assertThat(recovered.errorCode()).isEqualTo("AI_INTERRUPTED");
        assertThat(recovered.messages()).hasSize(2); assertThat(recovered.taskId()).isEqualTo(data.taskId);
        assertThat(chat.finish(owner, c.id()).taskId()).isEqualTo(data.taskId);
        assertThat(chat.get(owner, c.id()).result().status()).isEqualTo("READY");
    }

    @Test void deletedConversationCannotBeResurrectedByLateScoreCompletion() throws Exception {
        var c = chat.start(owner, CopilotWorkflowTest.input());
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        doAnswer(call -> { entered.countDown(); release.await(5, TimeUnit.SECONDS); return mapper.valueToTree(ScoringServiceTest.fixture(List.of())); }).when(ai).complete(anyList());
        var future = CompletableFuture.supplyAsync(() -> scoring.score(owner, c.id(), request()));
        try {
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue(); chat.delete(owner, c.id()); release.countDown();
            assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(CopilotException.class);
            restart(ai); assertThat(chat.list(owner)).isEmpty(); assertThat(count()).isZero();
        } finally { release.countDown(); }
    }

    @Test void failedHandoffCommitRollsBackNewConversationAndCanBeRetriedExactlyOnce() {
        replies(mapper.writeValueAsString(ScoringServiceTest.fixture(List.of())));
        var c = chat.start(owner, CopilotWorkflowTest.input()); var report = scoring.score(owner, c.id(), request());
        var faulty = spy(new MysqlCopilotStore(jdbc));
        doAnswer(call -> {
            CopilotStore.Entry entry = call.getArgument(0);
            if (entry.kind() == SCORE && entry.payload().contains("handoff-failure")) throw CopilotStore.unavailable();
            return call.callRealMethod();
        }).when(faulty).save(any());
        chat.setStore(faulty);
        assertThatThrownBy(() -> scoring.optimize(owner, report.id(), "s1", new ScoreModels.Handoff("handoff-failure"))).isInstanceOf(CopilotException.class);
        restart(ai); assertThat(chat.list(owner)).hasSize(1); assertThat(count()).isEqualTo(2);
        var fork = scoring.optimize(owner, report.id(), "s1", new ScoreModels.Handoff("handoff-failure")); restart(ai);
        assertThat(scoring.optimize(owner, report.id(), "s1", new ScoreModels.Handoff("handoff-failure")).id()).isEqualTo(fork.id());
        assertThat(count()).isEqualTo(3);
    }

    @Test void staleRevisionsAndWrongOwnersCannotOverwriteStoredData() {
        var c = chat.start(owner, CopilotWorkflowTest.input()); var old = store.find(CONVERSATION, owner, c.id()).orElseThrow();
        store.save(old);
        assertThatThrownBy(() -> store.save(old)).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> store.deleteConversation("USER:bob", c.id(), 2)).isInstanceOf(CopilotException.class);
        assertThat(chat.get(owner, c.id()).base()).isEqualTo(c.base());
    }

    @Test void storageOutageIsExplicitAndDoesNotDiscloseDriverMessages() throws Exception {
        var source = mock(DataSource.class); when(source.getConnection()).thenThrow(new java.sql.SQLException("private connection details"));
        var broken = new MysqlCopilotStore(new JdbcTemplate(source));
        assertThatThrownBy(() -> broken.find(CONVERSATION, owner, "c1"))
            .isInstanceOfSatisfying(CopilotException.class, e -> {
                assertThat(e.code()).isEqualTo("AI_TOOLS_STORAGE_UNAVAILABLE"); assertThat(e.getMessage()).doesNotContain("private");
            });
        verifyNoInteractions(ai);
    }
}
