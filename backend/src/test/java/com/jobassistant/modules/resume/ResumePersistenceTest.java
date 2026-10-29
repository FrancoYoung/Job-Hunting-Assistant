package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.OperationRow;
import com.jobassistant.modules.resume.repository.ResumeRepository;
import com.jobassistant.modules.resume.service.MysqlResumeService;
import com.jobassistant.modules.resume.service.ResumeException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import static org.assertj.core.api.Assertions.*;

/**
 * Explicit, real-MySQL P2 integration suite. No H2 fallback.
 * A's identity is a test fixture; its per-owner serialization is represented by a MySQL
 * connection-scoped advisory lock. Real A sessions/row locks are independently HTTP-tested.
 */
@EnabledIfEnvironmentVariable(named = "RESUME_MYSQL_TEST", matches = "true")
class ResumePersistenceTest {
    static DriverManagerDataSource dataSource;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager transactions;
    final ThreadLocal<CurrentUser> identity = new ThreadLocal<>();
    final String alice = "p2-a-" + UUID.randomUUID();
    final String bob = "p2-b-" + UUID.randomUUID();
    final String admin = "p2-admin-" + UUID.randomUUID();
    final MutableClock clock = new MutableClock(Instant.parse("2026-10-28T12:00:00Z"));
    ResumeRepository repository;
    MysqlResumeService service;

    final AccountApi accounts = new AccountApi() {
        public CurrentUser currentUser() {
            var user = identity.get();
            if (user == null) throw new ResumeException(401, "UNAUTHENTICATED", "Test identity absent");
            return user;
        }
        public CurrentActor currentActor() { return CurrentActor.forUser(currentUser()); }
        public void requireOwner(String kind, String id) {
            if (!"USER".equals(kind) || !currentUser().userId().equals(id)) throw ResumeException.missing();
        }
    };
    final AccountWriteGuard guard = owner -> {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        // This DriverManagerDataSource closes the physical connection when the transaction ends,
        // releasing GET_LOCK even on rollback. It never locks or edits A-owned tables.
        Integer acquired = jdbc.queryForObject("SELECT GET_LOCK(?,10)", Integer.class, "resume-p2-test:" + owner);
        assertThat(acquired).isEqualTo(1);
    };

    @BeforeAll static void migrateDedicatedMysqlDatabase() throws Exception {
        String url = System.getenv("DB_URL");
        assertThat(url).as("Explicit dedicated MySQL URL is mandatory")
                .startsWith("jdbc:mysql://127.0.0.1:3307/job_assistant_resume_p2?");
        dataSource = new DriverManagerDataSource(url, System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
        jdbc = new JdbcTemplate(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getCatalog()).isEqualTo("job_assistant_resume_p2");
        }
        Flyway.configure().dataSource(dataSource).cleanDisabled(true).validateMigrationNaming(true)
                .locations("classpath:db/migration/account", "classpath:db/migration/profile",
                        "classpath:db/migration/jobs", "classpath:db/migration/resume", "classpath:db/migration/aitools")
                .load().migrate();
    }

    @BeforeEach void setup() { act(alice); restart(); }

    @AfterEach void deleteOnlyThisTestsOwners() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            for (String owner : List.of(alice, bob, admin)) repository.deleteOwner(owner);
        });
        identity.remove();
    }

    void act(String owner) { identity.set(new CurrentUser(owner, "fictional", owner.equals(admin) ? "ADMIN" : "STUDENT")); }
    void restart() {
        repository = new ResumeRepository(jdbc);
        service = new MysqlResumeService(repository, accounts, guard, transactions, clock);
    }
    String operation() { return "op-" + UUID.randomUUID(); }
    MutationReceipt create(String title) { return service.create(new CreateRequest(operation(), title)); }
    MutationReceipt saved(String text) {
        var draft = create("虚构 P2 简历");
        return service.save(draft.resumeId(), new SaveRequest(operation(), null, null, manual(text)));
    }
    MutationReceipt saveAfter(MutationReceipt base, String text) {
        return service.save(base.resumeId(), new SaveRequest(operation(), base.versionId(), base.revision(), manual(text)));
    }
    MutationReceipt candidateTask(MutationReceipt base) {
        return service.startTask(base.resumeId(), new StartTaskRequest(operation(), TaskKind.CANDIDATE, base.versionId(), base.revision()));
    }
    CandidateEnvelope ready(MutationReceipt base, MutationReceipt task) {
        var document = confirmed(); var basis = basis();
        return new CandidateEnvelope(task.taskId(), alice, base.resumeId(), base.versionId(), base.revision(),
                document, basis, ContractDigests.sha256(document),
                new CandidateEnvelope.ValidationEvidence(CandidateEnvelope.ValidationResult.PASSED,
                        ContractDigests.sha256(document), ContractDigests.sha256(basis.profile()), ContractDigests.sha256(basis.target()),
                        "test-validator", clock.instant().minusSeconds(5)),
                CandidateEnvelope.Status.READY, List.of(), clock.instant().plusSeconds(60));
    }
    static ResumeDocument manual(String text) { return document(text, List.of(), ResumeDocument.Verification.MANUAL_UNVERIFIED); }
    static ResumeDocument confirmed() { return document("实现课程项目的任务查询接口。", List.of("fact-1"), ResumeDocument.Verification.CONFIRMED); }
    static ResumeDocument document(String text, List<String> facts, ResumeDocument.Verification verification) {
        return new ResumeDocument("resume.v1", "zh-CN", new ResumeDocument.Header("虚构同学", "软件开发实习", List.of()),
                List.of(new ResumeDocument.Section("projects", "项目经历", List.of(new ResumeDocument.Entry("project-1", "课程项目", null, null,
                        List.of(new ResumeDocument.Bullet(text, facts, verification)))))), ResumeDocument.Layout.defaults(), null);
    }
    static InputBasis basis() {
        return new InputBasis(new InputBasis.Profile("profile-1", "profile-r1", List.of(new InputBasis.Fact("fact-1", "project", "实现课程项目的任务查询接口。", true))),
                new InputBasis.Target("target-1", "target-r1", "虚构开发岗位", "JD", List.of("实现后端接口"), List.of()));
    }
    void code(String expected, Runnable work) {
        assertThatThrownBy(work::run).isInstanceOfSatisfying(ResumeException.class,
                error -> assertThat(error.code()).isEqualTo(expected));
    }
    List<Object> race(Supplier<?> first, Supplier<?> second) throws Exception {
        String owner = accounts.currentUser().userId();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> pending = new ArrayList<>();
            for (Supplier<?> work : List.of(first, second)) pending.add(pool.submit(() -> {
                act(owner); start.await();
                try { return work.get(); } catch (ResumeException error) { return error; }
                finally { identity.remove(); }
            }));
            start.countDown();
            return List.of(pending.get(0).get(20, TimeUnit.SECONDS), pending.get(1).get(20, TimeUnit.SECONDS));
        }
    }

    @Test void draftAndSavedContentSurviveNewServiceAndConnectionInstances() {
        var request = new CreateRequest(operation(), "虚构新简历");
        var draft = service.create(request);
        assertThat(service.get(draft.resumeId()).content()).isNull();
        assertThat(service.versions(draft.resumeId())).isEmpty();
        restart();
        assertThat(service.create(request)).isEqualTo(draft);
        var first = service.save(draft.resumeId(), new SaveRequest(operation(), null, null, manual("保留完整中文与 % & _ # 字符。")));
        restart();
        var stored = service.get(draft.resumeId());
        assertThat(stored.content().document()).isEqualTo(manual("保留完整中文与 % & _ # 字符。"));
        assertThat(stored.content().revision()).isEqualTo(first.revision());
        assertThat(stored.content().basis()).isNull();
        assertThat(service.list()).extracting(ResumeSummary::resumeId).containsExactly(draft.resumeId());
    }

    @Test void manualSaveRetainsImmutableOlderRevisionsAndDoesNotTouchAnotherResume() {
        var original = saved("第一份内容。"); var unrelated = saved("另一份内容。");
        var changed = saveAfter(original, "手工编辑后的内容。");
        assertThat(changed.versionId()).isEqualTo(original.versionId());
        assertThat(changed.revision()).isNotEqualTo(original.revision());
        assertThat(service.revision(original.resumeId(), original.versionId(), original.revision()).document()).isEqualTo(manual("第一份内容。"));
        assertThat(service.get(original.resumeId()).content().document()).isEqualTo(manual("手工编辑后的内容。"));
        assertThat(service.get(unrelated.resumeId()).content().document()).isEqualTo(manual("另一份内容。"));
        assertThat(service.versions(original.resumeId())).hasSize(1);
    }

    @Test void copyAndRestorePreserveTheirExactHistoricalContentAndBasis() {
        var first = saved("最初手工版本。"); var task = candidateTask(first);
        service.publishCandidate(ready(first, task));
        var ai = service.confirm(first.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId()));
        var copy = service.copy(ai.resumeId(), new CopyRequest(operation(), "独立副本", ai.versionId(), ai.revision()));
        var edited = saveAfter(ai, "后续手工内容。");
        var restored = service.restore(ai.resumeId(), new RestoreRequest(operation(), ai.versionId(), ai.revision(), edited.versionId(), edited.revision()));
        assertThat(restored.versionId()).isNotEqualTo(ai.versionId());
        assertThat(service.versions(ai.resumeId())).hasSize(3);
        assertThat(service.versions(copy.resumeId())).hasSize(1);
        assertThat(service.get(copy.resumeId()).content().document()).isEqualTo(confirmed());
        assertThat(service.get(copy.resumeId()).content().basis()).isEqualTo(basis());
        assertThat(service.get(restored.resumeId()).content().document()).isEqualTo(confirmed());
        assertThat(service.get(restored.resumeId()).content().basis()).isEqualTo(basis());
        assertThat(service.revision(ai.resumeId(), ai.versionId(), ai.revision()).document()).isEqualTo(confirmed());
    }

    @Test void foreignOwnersAndAdministratorCannotReadOrMutatePrivateResources() {
        var saved = saved("所有者私有内容。"); var task = candidateTask(saved);
        for (String other : List.of(bob, admin)) {
            act(other);
            assertThat(service.list()).isEmpty();
            code("RESOURCE_NOT_FOUND", () -> service.get(saved.resumeId()));
            code("RESOURCE_NOT_FOUND", () -> service.versions(saved.resumeId()));
            code("RESOURCE_NOT_FOUND", () -> service.revision(saved.resumeId(), saved.versionId(), saved.revision()));
            code("RESOURCE_NOT_FOUND", () -> service.rename(saved.resumeId(), new RenameRequest(operation(), "越权改名")));
            code("RESOURCE_NOT_FOUND", () -> saveAfter(saved, "越权正文"));
            code("RESOURCE_NOT_FOUND", () -> service.copy(saved.resumeId(), new CopyRequest(operation(), "越权副本", saved.versionId(), saved.revision())));
            code("RESOURCE_NOT_FOUND", () -> service.restore(saved.resumeId(), new RestoreRequest(operation(), saved.versionId(), saved.revision(), saved.versionId(), saved.revision())));
            code("RESOURCE_NOT_FOUND", () -> service.delete(saved.resumeId(), new DeleteRequest(operation(), saved.versionId(), saved.revision())));
            code("RESOURCE_NOT_FOUND", () -> service.task(saved.resumeId(), task.taskId()));
            code("RESOURCE_NOT_FOUND", () -> service.confirm(saved.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
            code("RESOURCE_NOT_FOUND", () -> service.abandon(saved.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
        }
        act(alice);
        assertThat(service.get(saved.resumeId()).content().document()).isEqualTo(manual("所有者私有内容。"));
    }

    @Test void sameOwnerCannotSubstituteAnotherResumesVersionRevisionOrTask() {
        var one = saved("正文一。"); var two = saved("正文二。"); var task = candidateTask(two);
        code("RESOURCE_NOT_FOUND", () -> service.revision(one.resumeId(), two.versionId(), two.revision()));
        code("RESOURCE_NOT_FOUND", () -> service.revision(one.resumeId(), one.versionId(), two.revision()));
        code("RESOURCE_NOT_FOUND", () -> service.copy(one.resumeId(), new CopyRequest(operation(), "交叉副本", two.versionId(), two.revision())));
        code("RESOURCE_NOT_FOUND", () -> service.restore(one.resumeId(), new RestoreRequest(operation(), two.versionId(), two.revision(), one.versionId(), one.revision())));
        code("RESOURCE_NOT_FOUND", () -> service.task(one.resumeId(), task.taskId()));
        code("RESOURCE_NOT_FOUND", () -> service.confirm(one.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
        code("RESOURCE_NOT_FOUND", () -> service.abandon(one.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
    }

    @Test void competingSavesHaveOneWinnerAndOneExplicitRevisionConflict() throws Exception {
        var base = saved("并发之前。");
        var results = race(() -> saveAfter(base, "标签页甲。"), () -> saveAfter(base, "标签页乙。"));
        assertThat(results.stream().filter(MutationReceipt.class::isInstance)).hasSize(1);
        assertThat(results.stream().filter(ResumeException.class::isInstance).map(ResumeException.class::cast).map(ResumeException::code))
                .containsExactly("REVISION_CONFLICT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_revision WHERE version_id=?", Integer.class, base.versionId())).isEqualTo(2);
        assertThat(service.revision(base.resumeId(), base.versionId(), base.revision()).document()).isEqualTo(manual("并发之前。"));
    }

    @Test void repeatedConcurrentCreateAndSaveProduceOnePersistedEffect() throws Exception {
        var request = new CreateRequest(operation(), "重复创建");
        var results = race(() -> service.create(request), () -> service.create(request));
        assertThat(results.get(0)).isEqualTo(results.get(1)).isInstanceOf(MutationReceipt.class);
        var draft = (MutationReceipt) results.get(0);
        var save = new SaveRequest(operation(), null, null, manual("同一次保存。"));
        var saved = race(() -> service.save(draft.resumeId(), save), () -> service.save(draft.resumeId(), save));
        assertThat(saved.get(0)).isEqualTo(saved.get(1)).isInstanceOf(MutationReceipt.class);
        assertThat(service.list()).hasSize(1);
        assertThat(service.versions(draft.resumeId())).hasSize(1);
    }

    @Test void anOlderOuterRepeatableReadSnapshotSeesTheCommittedReceiptAndNewVersion() {
        var draft = create("外层旧快照");
        var firstSave = new SaveRequest(operation(), null, null, manual("另一个连接先提交。"));
        var outer = new TransactionTemplate(transactions);
        outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        MutationReceipt finalReceipt = outer.execute(status -> {
            // Establish a consistent InnoDB snapshot before the other connection inserts
            // the first version, first revision and the idempotency receipt.
            assertThat(jdbc.queryForObject("SELECT current_version_id FROM resume_document WHERE resume_id=?", String.class, draft.resumeId())).isNull();
            MutationReceipt committed;
            try (var pool = Executors.newSingleThreadExecutor()) {
                committed = pool.submit(() -> {
                    act(alice);
                    try { return service.save(draft.resumeId(), firstSave); }
                    finally { identity.remove(); }
                }).get(20, TimeUnit.SECONDS);
            } catch (Exception error) { throw new AssertionError("Independent connection must commit before the retry", error); }
            assertThat(service.save(draft.resumeId(), firstSave)).isEqualTo(committed);
            // This further save needs the version/revision inserted after the old snapshot.
            return service.save(draft.resumeId(), new SaveRequest(operation(), committed.versionId(), committed.revision(), manual("旧事务中的后续合法保存。")));
        });
        assertThat(service.get(draft.resumeId()).content().revision()).isEqualTo(finalReceipt.revision());
        assertThat(service.get(draft.resumeId()).content().document()).isEqualTo(manual("旧事务中的后续合法保存。"));
        assertThat(service.versions(draft.resumeId())).hasSize(1);
    }

    @Test void operationKeyCannotBeReusedForDifferentPayloadOrCommand() {
        String key = operation(); var created = service.create(new CreateRequest(key, "原请求"));
        code("IDEMPOTENCY_CONFLICT", () -> service.create(new CreateRequest(key, "篡改请求")));
        code("IDEMPOTENCY_CONFLICT", () -> service.rename(created.resumeId(), new RenameRequest(key, "原请求")));
        assertThat(service.get(created.resumeId()).resume().title()).isEqualTo("原请求");
    }

    @Test void browserSuppliedConfirmedFlagCannotCreateAConfirmedFact() {
        var draft = create("客户端伪造确认标记");
        service.save(draft.resumeId(), new SaveRequest(operation(), null, null, confirmed()));
        var saved = service.get(draft.resumeId()).content();
        assertThat(saved.basis()).isNull();
        var bullet = saved.document().sections().getFirst().entries().getFirst().bullets().getFirst();
        assertThat(bullet.verification()).isEqualTo(ResumeDocument.Verification.MANUAL_UNVERIFIED);
        assertThat(bullet.factIds()).isEmpty();
        assertThat(bullet.text()).isEqualTo(confirmed().sections().getFirst().entries().getFirst().bullets().getFirst().text());
    }

    @Test void editingConfirmedTextOrItsEntryContextDropsThePriorApproval() {
        var base = saved("原始手工内容。"); var task = candidateTask(base);
        service.publishCandidate(ready(base, task));
        var ai = service.confirm(base.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId()));
        var current = ai;
        for (int variant = 0; variant < 5; variant++) {
            var original = confirmed(); var section = original.sections().getFirst(); var entry = section.entries().getFirst();
            var bullet = entry.bullets().getFirst();
            var changedBullet = variant == 0
                    ? new ResumeDocument.Bullet("新增但未经校验的成果。", bullet.factIds(), bullet.verification()) : bullet;
            var changedEntry = new ResumeDocument.Entry(entry.entryId(), variant == 1 ? "另一家公司" : entry.title(),
                    variant == 2 ? "新增职责" : entry.subtitle(), variant == 3 ? "2020 至 2021" : entry.period(), List.of(changedBullet));
            var changed = new ResumeDocument(original.schemaVersion(), original.language(), original.header(),
                    List.of(new ResumeDocument.Section(section.sectionId(), variant == 4 ? "新的经历类别" : section.title(), List.of(changedEntry))),
                    original.layout(), original.photo());
            var updated = service.save(current.resumeId(), new SaveRequest(operation(), current.versionId(), current.revision(), changed));
            var stored = service.get(current.resumeId()).content();
            var storedBullet = stored.document().sections().getFirst().entries().getFirst().bullets().getFirst();
            assertThat(storedBullet.verification()).as("changed text or context variant %s", variant)
                    .isEqualTo(ResumeDocument.Verification.MANUAL_UNVERIFIED);
            assertThat(storedBullet.factIds()).isEmpty();
            assertThat(stored.basis()).isEqualTo(basis());
            current = service.restore(current.resumeId(), new RestoreRequest(operation(), ai.versionId(), ai.revision(), updated.versionId(), updated.revision()));
        }
        assertThat(service.revision(ai.resumeId(), ai.versionId(), ai.revision()).document()).isEqualTo(confirmed());
    }

    @Test void concurrentCandidateConfirmationAndExpiredRetryReturnTheFirstReceipt() throws Exception {
        var base = saved("确认前内容。"); var task = candidateTask(base);
        service.publishCandidate(ready(base, task));
        assertThat(service.get(base.resumeId()).content().document()).isEqualTo(manual("确认前内容。"));
        var request = new CandidateEnvelope.ConfirmRequest(task.taskId());
        var results = race(() -> service.confirm(base.resumeId(), request), () -> service.confirm(base.resumeId(), request));
        assertThat(results.get(0)).isEqualTo(results.get(1)).isInstanceOf(MutationReceipt.class);
        clock.now.set(clock.instant().plus(Duration.ofDays(1)));
        restart();
        assertThat(service.confirm(base.resumeId(), request)).isEqualTo(results.get(0));
        assertThat(service.versions(base.resumeId())).hasSize(2);
        assertThat(service.get(base.resumeId()).content().document()).isEqualTo(confirmed());
    }

    @Test void unconfirmedCandidateCannotSaveAfterBaselineChangeOrExpiry() {
        var base = saved("基准内容。"); var task = candidateTask(base);
        service.publishCandidate(ready(base, task));
        var changed = saveAfter(base, "手工已推进。");
        code("REVISION_CONFLICT", () -> service.confirm(base.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
        var freshTask = candidateTask(changed); service.publishCandidate(ready(changed, freshTask));
        clock.now.set(clock.instant().plusSeconds(61));
        code("CANDIDATE_EXPIRED", () -> service.confirm(base.resumeId(), new CandidateEnvelope.ConfirmRequest(freshTask.taskId())));
        assertThat(service.versions(base.resumeId())).hasSize(1);
        assertThat(service.get(base.resumeId()).content().document()).isEqualTo(manual("手工已推进。"));
    }

    @Test void abandonedCandidateCannotBeConfirmedOrRepublished() {
        var base = saved("放弃前内容。"); var task = candidateTask(base); var candidate = ready(base, task);
        service.publishCandidate(candidate);
        assertThat(service.abandon(base.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())).state()).isEqualTo("ABANDONED");
        code("TASK_STATE_CONFLICT", () -> service.confirm(base.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId())));
        code("TASK_STATE_CONFLICT", () -> service.publishCandidate(candidate));
        assertThat(service.versions(base.resumeId())).hasSize(1);
    }

    @Test void operationInsertFailureRollsBackBothNewContentAndIdempotencyRecord() {
        var base = saved("事务前内容。"); long rows = repository.countOwnerData(alice);
        String failed = operation();
        var faulty = new ResumeRepository(jdbc) {
            @Override public void insertOperation(OperationRow row) {
                if (failed.equals(row.id())) throw new DataIntegrityViolationException("Synthetic operation insertion failure");
                super.insertOperation(row);
            }
        };
        var failingService = new MysqlResumeService(faulty, accounts, guard, transactions, clock);
        var request = new SaveRequest(failed, base.versionId(), base.revision(), manual("绝不能留下部分提交。"));
        assertThatThrownBy(() -> failingService.save(base.resumeId(), request)).isInstanceOf(DataIntegrityViolationException.class);
        restart();
        assertThat(repository.countOwnerData(alice)).isEqualTo(rows);
        assertThat(repository.findOperation(alice, failed)).isEmpty();
        assertThat(service.get(base.resumeId()).content().document()).isEqualTo(manual("事务前内容。"));
        var recovered = service.save(base.resumeId(), request);
        assertThat(service.save(base.resumeId(), request)).isEqualTo(recovered);
    }

    @Test void deleteClearsPrivateContentAndPreventsEveryKindOfLateTaskFromPublishing() {
        var base = saved("删除前私有内容。");
        List<MutationReceipt> tasks = new ArrayList<>();
        for (TaskKind kind : TaskKind.values()) tasks.add(service.startTask(base.resumeId(), new StartTaskRequest(operation(), kind, base.versionId(), base.revision())));
        var candidateTask = tasks.stream().filter(t -> service.task(base.resumeId(), t.taskId()).kind() == TaskKind.CANDIDATE).findFirst().orElseThrow();
        var candidate = ready(base, candidateTask); service.publishCandidate(candidate);
        var request = new DeleteRequest(operation(), base.versionId(), base.revision());
        var deleted = service.delete(base.resumeId(), request);
        restart();
        assertThat(service.delete(base.resumeId(), request)).isEqualTo(deleted);
        code("RESOURCE_NOT_FOUND", () -> service.get(base.resumeId()));
        code("RESOURCE_NOT_FOUND", () -> service.publishCandidate(candidate));
        for (var task : tasks) {
            code("RESOURCE_NOT_FOUND", () -> service.requireActiveTask(task.taskId()));
            assertThat(repository.findTask(task.taskId()).orElseThrow().payloadJson()).isNull();
            assertThat(repository.findTask(task.taskId()).orElseThrow().state()).isEqualTo("CANCELLED");
        }
        assertThat(repository.findDocument(base.resumeId()).orElseThrow().title()).isEmpty();
        assertThat(repository.findRevision(base.revision())).isEmpty();
        assertThat(repository.listVersions(base.resumeId())).isEmpty();
        assertThat(service.list()).isEmpty();
    }

    @Test void deletedCreateRetryAndStaleMutationsCannotResurrectTheTombstone() {
        var request = new CreateRequest(operation(), "不会复活"); var created = service.create(request);
        service.delete(created.resumeId(), new DeleteRequest(operation(), null, null));
        code("RESOURCE_NOT_FOUND", () -> service.create(request));
        code("RESOURCE_NOT_FOUND", () -> service.save(created.resumeId(), new SaveRequest(operation(), null, null, manual("迟到内容"))));
        code("RESOURCE_NOT_FOUND", () -> service.rename(created.resumeId(), new RenameRequest(operation(), "迟到改名")));
        assertThat(service.list()).isEmpty();
        assertThat(repository.findDocument(created.resumeId()).orElseThrow().state()).isEqualTo("DELETED");
    }

    @Test void resourceIdentifiersRemainCaseSensitiveInRealMysql() {
        var created = create("区分标识符大小写");
        String upper = created.resumeId().toUpperCase(Locale.ROOT);
        assertThat(upper).isNotEqualTo(created.resumeId());
        code("RESOURCE_NOT_FOUND", () -> service.get(upper));
        assertThat(repository.findDocument(upper)).isEmpty();
    }

    @Test void ownerDeletionPreparationQuarantinesTasksAndCleanupRemovesAllDDataOnlyForThatOwner() {
        var base = saved("账号删除前内容。"); var task = candidateTask(base); service.publishCandidate(ready(base, task));
        act(bob); var other = saved("他人内容仍保留。"); act(alice);
        new TransactionTemplate(transactions).executeWithoutResult(status -> repository.prepareOwnerDeletion(alice, clock.instant()));
        code("RESOURCE_NOT_FOUND", () -> service.get(base.resumeId()));
        code("RESOURCE_NOT_FOUND", () -> service.requireActiveTask(task.taskId()));
        assertThat(repository.findTask(task.taskId()).orElseThrow().payloadJson()).isNull();
        assertThat(repository.countOwnerData(alice)).isGreaterThan(0); // PREPARE isolates; CLEANUP erases bodies.
        new TransactionTemplate(transactions).executeWithoutResult(status -> repository.deleteOwner(alice));
        assertThat(repository.countOwnerData(alice)).isZero();
        assertThat(repository.findRevision(base.revision())).isEmpty();
        assertThat(repository.findTask(task.taskId())).isEmpty();
        act(bob);
        assertThat(service.get(other.resumeId()).content().document()).isEqualTo(manual("他人内容仍保留。"));
    }

    static final class MutableClock extends Clock {
        final AtomicReference<Instant> now;
        MutableClock(Instant value) { now = new AtomicReference<>(value); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    }
}
