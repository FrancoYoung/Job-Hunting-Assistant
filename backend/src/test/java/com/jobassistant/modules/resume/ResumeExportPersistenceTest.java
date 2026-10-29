package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.ExportModels.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.repository.ResumeExportRepository.ExportRow;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.service.render.*;
import com.jobassistant.modules.resume.service.render.ResumePdfRenderer.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;
import static org.assertj.core.api.Assertions.*;

/**
 * Real MySQL integration tests of persistence, coordination and authorization. The controlled
 * renderer returns a P1 fixture PDF to make races deterministic; actual XeLaTeX content and
 * layout are verified separately by docs/modules/resume/p3/verify-http.py.
 */
@EnabledIfEnvironmentVariable(named = "RESUME_MYSQL_TEST", matches = "true")
class ResumeExportPersistenceTest {
    static DriverManagerDataSource dataSource;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager transactions;
    static byte[] fixturePdf;
    static String fixtureSha;
    final ThreadLocal<CurrentUser> identity = new ThreadLocal<>();
    final String alice = "p3-a-" + UUID.randomUUID();
    final String bob = "p3-b-" + UUID.randomUUID();
    final String admin = "p3-admin-" + UUID.randomUUID();
    final Clock clock = Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), ZoneOffset.UTC);
    ResumeRepository resumes;
    ResumeExportRepository repository;
    MysqlResumeService workspace;
    PdfExportService service;
    ControlledRenderer renderer;
    final List<PdfExportService> extraServices = new ArrayList<>();

    final AccountApi accounts = new AccountApi() {
        public CurrentUser currentUser() {
            var current = identity.get();
            if (current == null) throw new ResumeException(401, "UNAUTHENTICATED", "No test identity");
            return current;
        }
        public CurrentActor currentActor() { return CurrentActor.forUser(currentUser()); }
        public void requireOwner(String kind, String owner) {
            if (!"USER".equals(kind) || !currentUser().userId().equals(owner)) throw ResumeException.missing();
        }
    };
    final AccountWriteGuard guard = owner -> {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        // Physical transaction connection closure releases this lock. No A-owned table is edited.
        assertThat(jdbc.queryForObject("SELECT GET_LOCK(?,10)", Integer.class, "resume-p3-test:" + owner)).isEqualTo(1);
    };

    @BeforeAll static void explicitDedicatedMysql() throws Exception {
        String url = System.getenv("DB_URL");
        assertThat(url).startsWith("jdbc:mysql://127.0.0.1:3307/job_assistant_resume_p2?");
        dataSource = new DriverManagerDataSource(url, System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
        jdbc = new JdbcTemplate(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getCatalog()).isEqualTo("job_assistant_resume_p2");
        }
        Flyway.configure().dataSource(dataSource).cleanDisabled(true).validateMigrationNaming(true)
            .locations("classpath:db/migration/account", "classpath:db/migration/profile", "classpath:db/migration/jobs",
                "classpath:db/migration/resume", "classpath:db/migration/aitools").load().migrate();
        fixturePdf = Files.readAllBytes(Path.of("../docs/modules/resume/p1/artifacts/standard.pdf"));
        fixtureSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fixturePdf));
    }

    @BeforeEach void setup() {
        act(alice);
        resumes = new ResumeRepository(jdbc);
        repository = new ResumeExportRepository(jdbc);
        workspace = new MysqlResumeService(resumes, accounts, guard, transactions, clock);
        renderer = new ControlledRenderer();
        service = start(repository, renderer);
        ReflectionTestUtils.setField(workspace, "exportJobs", service);
        assertThat(repository.ownsCoordinator()).as("No application must use the dedicated test DB while this suite runs").isTrue();
    }

    @AfterEach void cleanupOnlyOwnFictionalRecords() {
        if (renderer != null) renderer.releaseAll();
        if (service != null) service.close();
        extraServices.forEach(PdfExportService::close);
        if (resumes != null) new TransactionTemplate(transactions).executeWithoutResult(s -> {
            for (String owner : List.of(alice, bob, admin)) resumes.deleteOwner(owner);
        });
        identity.remove();
    }

    PdfExportService start(ResumeExportRepository storage, ResumePdfRenderer compiler) {
        var result = new PdfExportService(storage, resumes, accounts, guard, compiler, transactions, clock);
        result.start(); return result;
    }
    void act(String owner) { identity.set(new CurrentUser(owner, "fictional", owner.equals(admin) ? "ADMIN" : "STUDENT")); }
    String operation() { return "op-" + UUID.randomUUID(); }
    MutationReceipt saved(String text) {
        var draft = workspace.create(new CreateRequest(operation(), "虚构 P3 简历"));
        return workspace.save(draft.resumeId(), new SaveRequest(operation(), null, null, document(text)));
    }
    MutationReceipt save(MutationReceipt base, String text) {
        return workspace.save(base.resumeId(), new SaveRequest(operation(), base.versionId(), base.revision(), document(text)));
    }
    ExportView request(MutationReceipt base) { return service.request(base.resumeId(), new ExportRequest(base.versionId(), base.revision())); }
    static ResumeDocument document(String text) {
        return ResumePersistenceTest.manual(text);
    }
    static String text(ResumeDocument document) { return document.sections().getFirst().entries().getFirst().bullets().getFirst().text(); }
    void error(int status, String code, Runnable work) {
        assertThatThrownBy(work::run).isInstanceOfSatisfying(ResumeException.class, ex -> {
            assertThat(ex.status()).isEqualTo(status); assertThat(ex.code()).isEqualTo(code);
        });
    }
    static void eventually(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertThat(condition.getAsBoolean()).as("Asynchronous operation completed within 10 seconds").isTrue();
    }
    ExportView terminal(ExportView job) throws Exception {
        eventually(() -> Set.of("SUCCEEDED", "FAILED", "CANCELLED").contains(service.get(job.resumeId(), job.exportId()).status()));
        return service.get(job.resumeId(), job.exportId());
    }
    void succeeded(ExportView job) throws Exception { assertThat(terminal(job).status()).isEqualTo("SUCCEEDED"); }
    long rows(String owner) { return jdbc.queryForObject("SELECT COUNT(*) FROM resume_export WHERE owner_user_id=?", Long.class, owner); }

    @Test void trustedGenerationWorkerUsesFrozenOwnerWithoutRequestIdentity() throws Exception {
        var base=saved("P4 可信后台导出。");identity.remove();
        var job=service.requestForGeneration(alice,base.resumeId(),base.versionId(),base.revision());
        eventually(()->"SUCCEEDED".equals(service.getForGeneration(alice,base.resumeId(),job.exportId()).status()));
        assertThat(service.getForGeneration(alice,base.resumeId(),job.exportId()).revision()).isEqualTo(base.revision());
        error(404,"RESOURCE_NOT_FOUND",()->service.getForGeneration(bob,base.resumeId(),job.exportId()));
        error(404,"RESOURCE_NOT_FOUND",()->service.requestForGeneration(bob,base.resumeId(),base.versionId(),base.revision()));
        act(alice);assertThat(service.file(base.resumeId(),job.exportId(),true).bytes()).isEqualTo(fixturePdf);
    }

    @Test void trustedGenerationWorkerStillChecksActiveAccountBeforeEnqueue(){
        var base=saved("冻结后不能创建导出。");
        var blocked=new PdfExportService(repository,resumes,accounts,owner->{throw new ResumeException(409,"ACCOUNT_FROZEN","Frozen");},renderer,transactions,clock);
        identity.remove();
        error(409,"ACCOUNT_FROZEN",()->blocked.requestForGeneration(alice,base.resumeId(),base.versionId(),base.revision()));
        assertThat(rows(alice)).isZero();
        // The temporary facade shares the existing coordinator; no additional worker/coordinator was created.
    }

    @Test void exactRevisionSnapshotCacheAndBlobSurviveNewService() throws Exception {
        var base = saved("精确不可变内容 % & _ #。");
        var job = request(base); succeeded(job);
        assertThat(request(base).exportId()).isEqualTo(job.exportId());
        assertThat(renderer.calls).hasSize(1);
        var row = repository.find(job.exportId(), false).orElseThrow();
        var snapshot = ContractJson.read(row.snapshotJson(), PdfExportService.RenderSnapshot.class);
        assertThat(snapshot.document()).isEqualTo(document("精确不可变内容 % & _ #。"));
        assertThat(snapshot.ownerUserId()).isEqualTo(alice);
        assertThat(snapshot.revision()).isEqualTo(base.revision());
        assertThat(snapshot.basis()).isNull();
        assertThat(ContractDigests.sha256(snapshot)).isEqualTo(job.inputHash());
        assertThat(service.file(base.resumeId(), job.exportId(), false).bytes()).isEqualTo(fixturePdf);
        assertThat(service.file(base.resumeId(), job.exportId(), true).bytes()).isEqualTo(fixturePdf);
        assertThat(terminal(job).pdfSha256()).isEqualTo(fixtureSha);
        service.close();
        service = start(new ResumeExportRepository(jdbc), renderer);
        assertThat(service.get(base.resumeId(), job.exportId()).current()).isTrue();
        assertThat(request(base).exportId()).isEqualTo(job.exportId());
        assertThat(renderer.calls).hasSize(1);
    }

    @Test void lateOldRevisionNeverBecomesCurrentOrOverwritesNewSnapshot() throws Exception {
        var gate = renderer.block("旧请求后完成", false);
        var old = saved("旧请求后完成"); var olderJob = request(old); gate.started();
        var next = save(old, "新请求先完成"); var newestJob = request(next); succeeded(newestJob);
        assertThat(service.get(old.resumeId(), newestJob.exportId()).current()).isTrue();
        assertThat(service.get(old.resumeId(), olderJob.exportId()).current()).isFalse();
        gate.release.countDown(); succeeded(olderJob);
        assertThat(service.get(old.resumeId(), olderJob.exportId()).current()).isFalse();
        assertThat(service.get(old.resumeId(), newestJob.exportId()).current()).isTrue();
        assertThat(workspace.get(old.resumeId()).content().revision()).isEqualTo(next.revision());
        assertThat(renderer.calls).extracting(call -> text(call.document())).containsExactlyInAnyOrder("旧请求后完成", "新请求先完成");
        assertThat(service.list(old.resumeId(), old.versionId(), old.revision())).extracting(ExportView::exportId).containsExactly(olderJob.exportId());
        assertThat(request(old).exportId()).isEqualTo(olderJob.exportId());
    }

    @Test void overflowPreservesSavedContentAndPreviousPdfAndExplicitRetry() throws Exception {
        var base = saved("原成功内容"); var success = request(base); succeeded(success);
        renderer.failures.put("超量但保存成功", "OVERFLOW");
        var next = save(base, "超量但保存成功"); var failure = request(next);
        assertThat(terminal(failure).errorCode()).isEqualTo("OVERFLOW");
        assertThat(workspace.get(base.resumeId()).content().document()).isEqualTo(document("超量但保存成功"));
        assertThat(service.file(base.resumeId(), success.exportId(), true).bytes()).isEqualTo(fixturePdf);
        assertThat(service.get(base.resumeId(), success.exportId()).current()).isFalse();
        error(409, "EXPORT_NOT_READY", () -> service.file(base.resumeId(), failure.exportId(), true));
        var retry = request(next); assertThat(retry.exportId()).isNotEqualTo(failure.exportId());
        assertThat(terminal(retry).errorCode()).isEqualTo("OVERFLOW");
        assertThat(repository.bytes(success.exportId())).isEqualTo(fixturePdf);
    }

    @Test void templateRuntimeFontAndRendererIdentityEachInvalidateCache() throws Exception {
        var base = saved("同一保存内容"); var previous = request(base); succeeded(previous);
        var start = renderer.identity();
        var fonts = new HashMap<>(start.fontHashes()); fonts.put("cjk-regular.otf", "e".repeat(64));
        for (var changed : List.of(new RenderIdentity("b".repeat(64), start.runtimeId(), start.fontHashes(), start.rendererSha256()),
                new RenderIdentity(start.templateSha256(), "c".repeat(64), start.fontHashes(), start.rendererSha256()),
                new RenderIdentity(start.templateSha256(), start.runtimeId(), fonts, start.rendererSha256()),
                new RenderIdentity(start.templateSha256(), start.runtimeId(), start.fontHashes(), "f".repeat(64)))) {
            renderer.current.set(changed); var next = request(base); succeeded(next);
            assertThat(next.inputHash()).isNotEqualTo(previous.inputHash());
            assertThat(service.get(base.resumeId(), previous.exportId()).current()).isFalse();
            assertThat(service.get(base.resumeId(), next.exportId()).current()).isTrue();
            assertThat(renderer.calls.getLast().identity()).isEqualTo(changed);
            previous = next;
        }
        assertThat(renderer.calls).hasSize(5);
    }

    @Test void cachedJobsAndFilesRemainPrivateIncludingAdministratorAndWrongResume() throws Exception {
        var base = saved("私有正文"); var job = request(base); succeeded(job);
        for (String other : List.of(bob, admin)) {
            act(other);
            error(404, "RESOURCE_NOT_FOUND", () -> request(base));
            error(404, "RESOURCE_NOT_FOUND", () -> service.get(base.resumeId(), job.exportId()));
            error(404, "RESOURCE_NOT_FOUND", () -> service.list(base.resumeId(), base.versionId(), base.revision()));
            error(404, "RESOURCE_NOT_FOUND", () -> service.file(base.resumeId(), job.exportId(), true));
        }
        identity.remove(); error(401, "UNAUTHENTICATED", () -> service.file(base.resumeId(), job.exportId(), false));
        act(alice); var other = saved("另一份简历");
        error(404, "RESOURCE_NOT_FOUND", () -> service.get(other.resumeId(), job.exportId()));
        error(404, "RESOURCE_NOT_FOUND", () -> service.file(other.resumeId(), job.exportId(), false));
        error(404, "RESOURCE_NOT_FOUND", () -> service.request(other.resumeId(), new ExportRequest(base.versionId(), base.revision())));
    }

    @Test void candidatePreviewCarriesBasisButCannotBecomeFormalDownloadOrVersion() throws Exception {
        var base = saved("候选之前");
        var task = workspace.startTask(base.resumeId(), new StartTaskRequest(operation(), TaskKind.CANDIDATE, base.versionId(), base.revision()));
        var candidate = ResumePersistenceTest.confirmed(); var basis = ResumePersistenceTest.basis();
        workspace.publishCandidate(new CandidateEnvelope(task.taskId(), alice, base.resumeId(), base.versionId(), base.revision(),
            candidate, basis, ContractDigests.sha256(candidate), new CandidateEnvelope.ValidationEvidence(
                CandidateEnvelope.ValidationResult.PASSED, ContractDigests.sha256(candidate), ContractDigests.sha256(basis.profile()),
                ContractDigests.sha256(basis.target()), "test-validator", clock.instant().minusSeconds(1)),
            CandidateEnvelope.Status.READY, List.of(), clock.instant().plusSeconds(60)));
        var preview = service.candidate(base.resumeId(), task.taskId()); succeeded(preview);
        assertThat(preview.scope()).isEqualTo("CANDIDATE"); assertThat(preview.current()).isFalse();
        assertThat(service.candidate(base.resumeId(), task.taskId()).exportId()).isEqualTo(preview.exportId());
        assertThat(service.file(base.resumeId(), preview.exportId(), false).bytes()).isEqualTo(fixturePdf);
        error(409, "CANDIDATE_NOT_SAVED", () -> service.file(base.resumeId(), preview.exportId(), true));
        assertThat(workspace.versions(base.resumeId())).hasSize(1);
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
        var snapshot = ContractJson.read(repository.find(preview.exportId(), false).orElseThrow().snapshotJson(), PdfExportService.RenderSnapshot.class);
        assertThat(snapshot.document()).isEqualTo(candidate); assertThat(snapshot.basis()).isEqualTo(basis);
        assertThat(service.list(base.resumeId(), base.versionId(), base.revision())).isEmpty();
        workspace.abandon(base.resumeId(), new CandidateEnvelope.ConfirmRequest(task.taskId()));
        error(404, "RESOURCE_NOT_FOUND", () -> service.file(base.resumeId(), preview.exportId(), false));
        assertThat(repository.find(preview.exportId(), false)).isEmpty();
    }

    @Test void deletingRunningExportWaitsForRendererCleanupAndCannotResurrectBlob() throws Exception {
        var gate = renderer.block("删除期间工作", true);
        var base = saved("删除期间工作"); var job = request(base); gate.started();
        workspace.delete(base.resumeId(), new DeleteRequest(operation(), base.versionId(), base.revision()));
        assertThat(gate.interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(service.cancelResume(base.resumeId())).isFalse();
        error(404, "RESOURCE_NOT_FOUND", () -> service.get(base.resumeId(), job.exportId()));
        error(404, "RESOURCE_NOT_FOUND", () -> service.file(base.resumeId(), job.exportId(), false));
        assertThat(repository.find(job.exportId(), false)).isEmpty();
        gate.release.countDown(); eventually(() -> service.cancelResume(base.resumeId()));
        assertThat(rows(alice)).isZero();
        assertThat(workspace.list()).isEmpty();
    }

    @Test void workerAndQueueBoundRejectSeventhDistinctJobThenReleaseCapacity() throws Exception {
        var jobs = new ArrayList<ExportView>(); var revisions = new ArrayList<MutationReceipt>();
        for (int i = 0; i < 7; i++) { renderer.block("容量" + i, false); revisions.add(saved("容量" + i)); }
        for (int i = 0; i < 6; i++) jobs.add(request(revisions.get(i)));
        eventually(() -> renderer.calls.size() == 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_export WHERE owner_user_id=? AND status='QUEUED'", Integer.class, alice)).isEqualTo(4);
        error(503, "BUSY", () -> request(revisions.get(6)));
        assertThat(rows(alice)).isEqualTo(6);
        // A cache hit must not consume a seventh slot.
        assertThat(request(revisions.getFirst()).exportId()).isEqualTo(jobs.getFirst().exportId());
        renderer.releaseAll(); for (var job : jobs) succeeded(job);
        var retry = request(revisions.get(6)); succeeded(retry);
        assertThat(rows(alice)).isEqualTo(7);
    }

    @Test void secondCoordinatorCannotDispatchOrInvalidateFirstInstancesRunningWork() throws Exception {
        var gate = renderer.block("唯一协调器", false);
        var base = saved("唯一协调器"); var active = request(base); gate.started();
        var secondRepository = new ResumeExportRepository(jdbc);
        var second = start(secondRepository, renderer); extraServices.add(second);
        assertThat(secondRepository.ownsCoordinator()).isFalse();
        assertThat(service.get(base.resumeId(), active.exportId()).status()).isEqualTo("RUNNING");
        assertThat(second.request(base.resumeId(), new ExportRequest(base.versionId(), base.revision())).exportId()).isEqualTo(active.exportId());
        var distinct = saved("第二实例不能派发");
        error(503, "WORKER_UNAVAILABLE", () -> second.request(distinct.resumeId(), new ExportRequest(distinct.versionId(), distinct.revision())));
        gate.release.countDown(); succeeded(active);
        assertThat(terminal(active).errorCode()).isNull();
    }

    @Test void restartRecoversOrphanQueuedAndRunningRowsAndAllowsExplicitRetry() throws Exception {
        var base = saved("重启恢复内容"); service.close();
        var snapshot = new PdfExportService.RenderSnapshot(alice, base.resumeId(), base.versionId(), base.revision(),
            "SAVED", null, document("重启恢复内容"), null, renderer.identity());
        var ids = new ArrayList<String>();
        new TransactionTemplate(transactions).executeWithoutResult(s -> {
            for (String state : List.of("QUEUED", "RUNNING")) {
                String id = UUID.randomUUID().toString(); ids.add(id);
                repository.insert(new ExportRow(id, alice, base.resumeId(), base.versionId(), base.revision(), "SAVED", null,
                    ContractDigests.sha256(snapshot), ContractJson.write(snapshot), state, null, null, "dead-worker", clock.instant(), clock.instant()));
            }
        });
        service = start(new ResumeExportRepository(jdbc), renderer);
        for (String id : ids) {
            var recovered = service.get(base.resumeId(), id);
            assertThat(recovered.status()).isEqualTo("FAILED"); assertThat(recovered.errorCode()).isEqualTo("WORKER_INTERRUPTED");
            error(409, "EXPORT_NOT_READY", () -> service.file(base.resumeId(), id, true));
        }
        var retry = request(base); succeeded(retry);
        assertThat(ids).doesNotContain(retry.exportId()); assertThat(renderer.calls).hasSize(1);
    }

    @Test void ownerCleanupDropsOnlyItsBlobsAndBlocksLatePublication() throws Exception {
        var completed = saved("注销前成功"); var pdf = request(completed); succeeded(pdf);
        var gate = renderer.block("注销时正在编译", true);
        var running = saved("注销时正在编译"); var job = request(running); gate.started();
        act(bob); var unrelated = saved("另一学生保留"); var otherPdf = request(unrelated); succeeded(otherPdf); act(alice);
        new TransactionTemplate(transactions).executeWithoutResult(s -> resumes.prepareOwnerDeletion(alice, clock.instant()));
        assertThat(service.cancelOwner(alice)).isFalse();
        assertThat(gate.interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(rows(alice)).isZero();
        error(404, "RESOURCE_NOT_FOUND", () -> service.file(completed.resumeId(), pdf.exportId(), false));
        gate.release.countDown(); eventually(() -> service.cancelOwner(alice));
        new TransactionTemplate(transactions).executeWithoutResult(s -> resumes.deleteOwner(alice));
        assertThat(resumes.countOwnerData(alice)).isZero(); assertThat(repository.find(job.exportId(), false)).isEmpty();
        act(bob); assertThat(service.file(unrelated.resumeId(), otherPdf.exportId(), true).bytes()).isEqualTo(fixturePdf);
    }

    @Test void pendingFileAndMissingRevisionNeverFallBackToAnotherPdf() throws Exception {
        var gate = renderer.block("等待中的内容", false);
        var base = saved("等待中的内容"); var job = request(base); gate.started();
        error(409, "EXPORT_NOT_READY", () -> service.file(base.resumeId(), job.exportId(), false));
        error(404, "RESOURCE_NOT_FOUND", () -> service.request(base.resumeId(), new ExportRequest(base.versionId(), "missing-revision")));
        error(404, "RESOURCE_NOT_FOUND", () -> service.list(base.resumeId(), "missing-version", base.revision()));
        assertThat(renderer.calls).hasSize(1); assertThat(rows(alice)).isEqualTo(1);
        gate.release.countDown(); succeeded(job);
    }

    @Test void storageFailureAfterRenderIsRepairedOnlyAfterWorkerFinishesAndCanRetry() throws Exception {
        service.close();
        var failedWrites = new AtomicInteger();
        var outage = new ResumeExportRepository(jdbc) {
            @Override public void finish(String id, String token, byte[] bytes, String sha, String error, Instant time) {
                // Lose both the successful publication and the worker's failure publication.
                // Actual writes still use MySQL; this injects a temporary storage exception only.
                if (failedWrites.getAndIncrement() < 2)
                    throw new org.springframework.dao.DataAccessResourceFailureException("Injected private test storage outage");
                super.finish(id, token, bytes, sha, error, time);
            }
        };
        service = start(outage, renderer);
        var base = saved("编译已结束但两次落库均失败"); var job = request(base);
        eventually(() -> failedWrites.get() >= 2
            && ((Map<?, ?>) ReflectionTestUtils.getField(service, "work")).isEmpty());
        assertThat(outage.find(job.exportId(), false).orElseThrow().status()).isEqualTo("RUNNING");
        assertThat(renderer.calls).hasSize(1);
        var repaired = service.get(base.resumeId(), job.exportId());
        assertThat(repaired.status()).isEqualTo("FAILED");
        assertThat(repaired.errorCode()).isEqualTo("WORKER_INTERRUPTED");
        assertThat(repaired.pdfSha256()).isNull();
        error(409, "EXPORT_NOT_READY", () -> service.file(base.resumeId(), job.exportId(), true));
        var retry = request(base); succeeded(retry);
        assertThat(retry.exportId()).isNotEqualTo(job.exportId());
        assertThat(renderer.calls).hasSize(2);
        assertThat(service.file(base.resumeId(), retry.exportId(), true).bytes()).isEqualTo(fixturePdf);
    }

    @Test void idleCoordinatorReacquiresButNeverRecoversAnotherLiveInstancesJobs() throws Exception {
        var existing = saved("轮询重获协调器"); var existingJob = request(existing); succeeded(existingJob);
        eventually(() -> ((Map<?, ?>) ReflectionTestUtils.getField(service, "work")).isEmpty());
        repository.releaseCoordinator(); assertThat(repository.ownsCoordinator()).isFalse();
        assertThat(service.get(existing.resumeId(), existingJob.exportId()).status()).isEqualTo("SUCCEEDED");
        assertThat(repository.ownsCoordinator()).as("Authorized polling reconnects an idle coordinator").isTrue();
        repository.releaseCoordinator();
        var base = saved("请求自动重获协调器"); var initial = request(base); succeeded(initial);
        assertThat(repository.ownsCoordinator()).isTrue();
        eventually(() -> ((Map<?, ?>) ReflectionTestUtils.getField(service, "work")).isEmpty());

        repository.releaseCoordinator();
        var replacementRepository = new ResumeExportRepository(jdbc);
        var replacement = start(replacementRepository, renderer); extraServices.add(replacement);
        assertThat(replacementRepository.ownsCoordinator()).isTrue();
        var gate = renderer.block("新协调器仍在处理", false);
        var running = saved("新协调器仍在处理");
        var live = replacement.request(running.resumeId(), new ExportRequest(running.versionId(), running.revision()));
        gate.started();
        service.start(); assertThat(repository.ownsCoordinator()).isFalse();
        // Polling from the old instance must neither repair nor interrupt a different worker token.
        assertThat(service.get(running.resumeId(), live.exportId()).status()).isEqualTo("RUNNING");
        assertThat(request(running).exportId()).isEqualTo(live.exportId());
        var another = saved("原实例仍不能派发");
        error(503, "WORKER_UNAVAILABLE", () -> request(another));
        assertThat(replacement.get(running.resumeId(), live.exportId()).status()).isEqualTo("RUNNING");
        gate.release.countDown(); succeeded(live);
        assertThat(service.get(running.resumeId(), live.exportId()).errorCode()).isNull();
        replacement.close();
        var afterRelease = request(another); succeeded(afterRelease);
        assertThat(repository.ownsCoordinator()).isTrue();
        assertThat(service.get(running.resumeId(), live.exportId()).status()).isEqualTo("SUCCEEDED");
    }

    @Test void fictionalPhotoMetadataChangeAndRemovalBindSnapshotsAndInvalidateOldExports() throws Exception {
        // Production writes intentionally reject new photo references until E's ownership API is
        // available. These trusted fixture revisions exercise D's snapshot metadata only. The
        // controlled renderer does not load a photo or prove E integration/photo layout.
        var original = saved("照片元数据测试正文"); var plainPdf = request(original); succeeded(plainPdf);
        var plain = document("照片元数据测试正文");
        var photoOne = new ResumeDocument.Photo("fictional-photo-one", "a".repeat(64), "image/png", 300, 400);
        var withOne = new ResumeDocument(plain.schemaVersion(), plain.language(), plain.header(), plain.sections(), plain.layout(), photoOne);
        var first = insertPhotoFixtureRevision(original, withOne); var firstPdf = request(first); succeeded(firstPdf);
        assertThat(service.get(original.resumeId(), plainPdf.exportId()).current()).isFalse();
        assertThat(firstPdf.inputHash()).isNotEqualTo(plainPdf.inputHash());
        var firstSnapshot = ContractJson.read(repository.find(firstPdf.exportId(), false).orElseThrow().snapshotJson(), PdfExportService.RenderSnapshot.class);
        assertThat(firstSnapshot.document()).isEqualTo(withOne);
        assertThat(firstSnapshot.document().photo()).isEqualTo(photoOne);
        assertThat(firstSnapshot.revision()).isEqualTo(first.revision());
        assertThat(ContractDigests.sha256(firstSnapshot)).isEqualTo(firstPdf.inputHash());

        var photoTwo = new ResumeDocument.Photo("fictional-photo-two", "b".repeat(64), "image/png", 300, 400);
        var withTwo = new ResumeDocument(plain.schemaVersion(), plain.language(), plain.header(), plain.sections(), plain.layout(), photoTwo);
        var second = insertPhotoFixtureRevision(first, withTwo); var secondPdf = request(second); succeeded(secondPdf);
        assertThat(secondPdf.inputHash()).isNotEqualTo(firstPdf.inputHash());
        assertThat(service.get(original.resumeId(), firstPdf.exportId()).current()).isFalse();
        assertThat(service.get(original.resumeId(), secondPdf.exportId()).current()).isTrue();
        assertThat(renderer.calls.getLast().document().photo()).isEqualTo(photoTwo);
        assertThat(ContractJson.read(repository.find(secondPdf.exportId(), false).orElseThrow().snapshotJson(),
            PdfExportService.RenderSnapshot.class).document()).isEqualTo(withTwo);
        // Also isolate the document component: even holding every ID constant, photo metadata
        // changes the digest. This is stronger than only observing the new revision ID.
        var changedMetadataOnly = new PdfExportService.RenderSnapshot(firstSnapshot.ownerUserId(), firstSnapshot.resumeId(),
            firstSnapshot.versionId(), firstSnapshot.revision(), firstSnapshot.scope(), firstSnapshot.candidateTaskId(),
            withTwo, firstSnapshot.basis(), firstSnapshot.identity());
        assertThat(ContractDigests.sha256(changedMetadataOnly)).isNotEqualTo(firstPdf.inputHash());
        assertThat(request(first).exportId()).isEqualTo(firstPdf.exportId());
        assertThat(ContractJson.read(repository.find(firstPdf.exportId(), false).orElseThrow().snapshotJson(),
            PdfExportService.RenderSnapshot.class).document().photo()).isEqualTo(photoOne);

        // Removal is already a supported normal save operation and needs no new E ownership grant.
        var removed = save(second, "照片元数据测试正文"); var removedPdf = request(removed); succeeded(removedPdf);
        assertThat(removedPdf.inputHash()).isNotEqualTo(secondPdf.inputHash());
        assertThat(service.get(original.resumeId(), secondPdf.exportId()).current()).isFalse();
        assertThat(service.get(original.resumeId(), removedPdf.exportId()).current()).isTrue();
        assertThat(renderer.calls.getLast().document().photo()).isNull();
        assertThat(ContractJson.read(repository.find(removedPdf.exportId(), false).orElseThrow().snapshotJson(),
            PdfExportService.RenderSnapshot.class).document().photo()).isNull();
        assertThat(renderer.calls).hasSize(4);
    }

    @Test void historicalSuccessAndFailedRetryKeepTheirFrozenResourceIdentity() throws Exception {
        var frozen = renderer.identity();
        var first = saved("已成功的历史修订"); var firstPdf = request(first); succeeded(firstPdf);
        renderer.failures.put("旧资源下失败的历史修订", "OVERFLOW");
        var failedRevision = save(first, "旧资源下失败的历史修订"); var failedPdf = request(failedRevision);
        assertThat(terminal(failedPdf).errorCode()).isEqualTo("OVERFLOW");
        var current = save(failedRevision, "新的当前修订");
        var changed = new RenderIdentity("b".repeat(64), frozen.runtimeId(), frozen.fontHashes(), frozen.rendererSha256());
        renderer.current.set(changed);
        renderer.rejectIdentityDrift = true;

        var historical = request(first);
        assertThat(historical.exportId()).isEqualTo(firstPdf.exportId());
        assertThat(historical.inputHash()).isEqualTo(firstPdf.inputHash());
        assertThat(historical.current()).isFalse();
        assertThat(renderer.calls).hasSize(2);
        assertThat(ContractJson.read(repository.find(historical.exportId(), false).orElseThrow().snapshotJson(),
            PdfExportService.RenderSnapshot.class).identity()).isEqualTo(frozen);
        assertThat(service.file(first.resumeId(), firstPdf.exportId(), true).bytes()).isEqualTo(fixturePdf);
        renderer.identityUnavailable = true;
        try {
            var unavailableEnvironmentCacheHit = request(first);
            assertThat(unavailableEnvironmentCacheHit.exportId()).isEqualTo(firstPdf.exportId());
            assertThat(unavailableEnvironmentCacheHit.status()).isEqualTo("SUCCEEDED");
            assertThat(unavailableEnvironmentCacheHit.inputHash()).isEqualTo(firstPdf.inputHash());
            assertThat(renderer.calls).hasSize(2);
        } finally { renderer.identityUnavailable = false; }

        // Failure retry must ask for the original resource set. This controlled renderer now
        // rejects that unavailable identity, matching the production bridge's drift behavior.
        renderer.failures.remove("旧资源下失败的历史修订");
        var retry = request(failedRevision);
        assertThat(retry.exportId()).isNotEqualTo(failedPdf.exportId());
        assertThat(retry.inputHash()).isEqualTo(failedPdf.inputHash());
        assertThat(terminal(retry).errorCode()).isEqualTo("RESOURCE_CHANGED");
        assertThat(renderer.calls.getLast().identity()).isEqualTo(frozen);
        assertThat(ContractJson.read(repository.find(retry.exportId(), false).orElseThrow().snapshotJson(),
            PdfExportService.RenderSnapshot.class).identity()).isEqualTo(frozen);
        error(409, "EXPORT_NOT_READY", () -> service.file(first.resumeId(), retry.exportId(), true));
        var currentPdf = request(current); succeeded(currentPdf);
        assertThat(renderer.calls.getLast().identity()).isEqualTo(changed);
        assertThat(service.get(first.resumeId(), currentPdf.exportId()).current()).isTrue();
        assertThat(renderer.calls).hasSize(4);
    }

    MutationReceipt insertPhotoFixtureRevision(MutationReceipt base, ResumeDocument document) {
        return new TransactionTemplate(transactions).execute(s -> {
            guard.requireActiveUserForWrite(alice);
            var current = resumes.lockDocument(base.resumeId()).orElseThrow();
            assertThat(current.owner()).isEqualTo(alice);
            assertThat(current.currentRevision()).isEqualTo(base.revision());
            String revision = UUID.randomUUID().toString();
            resumes.insertRevision(new RevisionRow(revision, base.versionId(), ContractJson.write(document), null,
                ContractDigests.sha256(document), clock.instant()));
            resumes.updateVersionHead(base.versionId(), revision);
            resumes.updateDocument(new DocumentRow(current.id(), current.owner(), current.title(), current.state(),
                base.versionId(), revision, current.createdAt(), clock.instant()));
            return new MutationReceipt(operation(), "SAVE", base.resumeId(), base.versionId(), revision, null, clock.instant());
        });
    }

    static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        final boolean cleanupAfterInterrupt;
        Gate(boolean cleanupAfterInterrupt) { this.cleanupAfterInterrupt = cleanupAfterInterrupt; }
        void started() throws InterruptedException { assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue(); }
        void waitForRelease() {
            entered.countDown(); boolean interruptedFlag = false;
            while (release.getCount() > 0) {
                try { release.await(); }
                catch (InterruptedException exception) {
                    interrupted.countDown(); interruptedFlag = true;
                    if (!cleanupAfterInterrupt) { Thread.currentThread().interrupt(); throw new RenderException("INTERRUPTED"); }
                }
            }
            if (interruptedFlag) Thread.currentThread().interrupt();
        }
    }
    record Invocation(ResumeDocument document, RenderIdentity identity) { }
    static final class ControlledRenderer implements ResumePdfRenderer {
        final AtomicReference<RenderIdentity> current = new AtomicReference<>(new RenderIdentity("a".repeat(64), "1".repeat(64),
            Map.of("cjk-regular.otf", "2".repeat(64), "cjk-bold.otf", "3".repeat(64),
                "latin-regular.otf", "4".repeat(64), "latin-bold.otf", "5".repeat(64)), "6".repeat(64)));
        final List<Invocation> calls = new CopyOnWriteArrayList<>();
        final Map<String, Gate> gates = new ConcurrentHashMap<>();
        final Map<String, String> failures = new ConcurrentHashMap<>();
        volatile boolean rejectIdentityDrift;
        volatile boolean identityUnavailable;
        public RenderIdentity identity() {
            if (identityUnavailable) throw new RenderException("RENDERER_UNAVAILABLE");
            return current.get();
        }
        public RenderedPdf render(ResumeDocument document, RenderIdentity expected) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("Compiler must not hold an SQL transaction").isFalse();
            calls.add(new Invocation(document, expected));
            if (rejectIdentityDrift && !current.get().equals(expected)) throw new RenderException("RESOURCE_CHANGED");
            String text = text(document); var gate = gates.get(text); if (gate != null) gate.waitForRelease();
            if (failures.containsKey(text)) throw new RenderException(failures.get(text));
            return new RenderedPdf(fixturePdf, fixtureSha);
        }
        Gate block(String text, boolean cleanupAfterInterrupt) {
            var gate = new Gate(cleanupAfterInterrupt); gates.put(text, gate); return gate;
        }
        void releaseAll() { gates.values().forEach(gate -> gate.release.countDown()); }
    }
}
