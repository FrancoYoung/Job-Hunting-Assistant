package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.ExportModels.ExportView;
import com.jobassistant.modules.resume.api.v1.GenerationModels.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.repository.GenerationRepository.Row;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.service.generation.GenerationPipeline;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real MySQL transactions/races with controlled B/C/model/E/PDF ports, not a live-model acceptance claim. */
@EnabledIfEnvironmentVariable(named="RESUME_MYSQL_TEST",matches="true")
class ResumeGenerationPersistenceTest {
    static DriverManagerDataSource dataSource;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager transactions;
    final ThreadLocal<CurrentUser> identity=new ThreadLocal<>();
    final String alice="p4-a-"+UUID.randomUUID(),bob="p4-b-"+UUID.randomUUID(),admin="p4-admin-"+UUID.randomUUID();
    final Set<String> disabled=ConcurrentHashMap.newKeySet();
    final Clock clock=Clock.fixed(Instant.parse("2026-10-29T00:00:00Z"),ZoneOffset.UTC);
    final AtomicInteger modelCalls=new AtomicInteger();
    final AtomicReference<BiFunction<InputBasis,Runnable,GenerationPipeline.Result>> behavior=new AtomicReference<>();
    final AtomicReference<String> pdfState=new AtomicReference<>("SUCCEEDED");
    final Map<String,ExportView> exports=new ConcurrentHashMap<>();
    final List<Gate> gates=new ArrayList<>();
    final List<ResumeGenerationService> extraServices=new ArrayList<>();
    ResumeRepository resumes;
    GenerationRepository repository;
    MysqlResumeService workspace;
    ResumeGenerationService service;
    GenerationPipeline pipeline;
    PdfExportService pdf;
    final AccountApi accounts=new AccountApi(){
        public CurrentUser currentUser(){var u=identity.get();if(u==null)throw new ResumeException(401,"UNAUTHENTICATED","No identity");return u;}
        public CurrentActor currentActor(){return CurrentActor.forUser(currentUser());}
        public void requireOwner(String kind,String owner){if(!"USER".equals(kind)||!currentUser().userId().equals(owner))throw ResumeException.missing();}
    };
    final AccountWriteGuard guard=owner->{
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(jdbc.queryForObject("SELECT GET_LOCK(?,10)",Integer.class,"resume-p4-test:"+owner)).isEqualTo(1);
        if(disabled.contains(owner))throw new ResumeException(403,"ACCOUNT_NOT_ACTIVE","Frozen fictional account");
    };
    @BeforeAll static void explicitDedicatedMysql(){
        String url=System.getenv("DB_URL");
        assertThat(url).startsWith("jdbc:mysql://127.0.0.1:3307/job_assistant_resume_p2?");
        dataSource=new DriverManagerDataSource(url,System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
        jdbc=new JdbcTemplate(dataSource);transactions=new DataSourceTransactionManager(dataSource);
        Flyway.configure().dataSource(dataSource).cleanDisabled(true).validateMigrationNaming(true)
            .locations("classpath:db/migration/account","classpath:db/migration/profile","classpath:db/migration/jobs",
                "classpath:db/migration/resume","classpath:db/migration/aitools").load().migrate();
    }
    @BeforeEach void setup(){
        act(alice);resumes=new ResumeRepository(jdbc);repository=new GenerationRepository(jdbc);
        workspace=new MysqlResumeService(resumes,accounts,guard,transactions,clock);
        pipeline=mock(GenerationPipeline.class);pdf=mock(PdfExportService.class);
        when(pipeline.capabilities()).thenReturn(new GenerationPipeline.Capabilities(true,true,true,true,List.of()));
        when(pipeline.capture(anyString(),anyString())).thenAnswer(call->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(accounts.currentUser().userId()).isEqualTo(call.getArgument(0));return basis();});
        behavior.set((basis,validating)->{validating.run();return result(basis);});
        when(pipeline.generate(any(InputBasis.class),any(Runnable.class))).thenAnswer(call->{
            assertThat(identity.get()).as("No request principal inherited into workers").isNull();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            modelCalls.incrementAndGet();return behavior.get().apply(call.getArgument(0),call.getArgument(1));});
        when(pdf.requestForGeneration(anyString(),anyString(),anyString(),anyString())).thenAnswer(call->{
            assertThat(identity.get()).isNull();assertThat(call.<String>getArgument(0)).isEqualTo(alice);
            String id=UUID.randomUUID().toString();var view=new ExportView(id,call.getArgument(1),call.getArgument(2),call.getArgument(3),
                "a".repeat(64),"QUEUED",null,clock.instant(),clock.instant(),true,"SAVED_REVISION",null);exports.put(id,view);return view;});
        when(pdf.getForGeneration(anyString(),anyString(),anyString())).thenAnswer(call->{
            var v=exports.get(call.<String>getArgument(2));String state=pdfState.get();
            return new ExportView(v.exportId(),v.resumeId(),v.versionId(),v.revision(),v.inputHash(),state,
                state.equals("FAILED")?"OVERFLOW":null,v.createdAt(),v.updatedAt(),true,v.scope(),state.equals("SUCCEEDED")?"b".repeat(64):null);});
        service=start(resumes,repository);ReflectionTestUtils.setField(workspace,"generationJobs",service);
        assertThat(repository.ownsCoordinator()).as("No application may use the dedicated test database during this suite").isTrue();
    }
    ResumeGenerationService start(ResumeRepository storage,GenerationRepository jobs){
        var value=new ResumeGenerationService(storage,jobs,accounts,guard,pipeline,pdf,transactions,clock);value.start();return value;
    }
    @AfterEach void cleanupOnlyFictionalRecords(){
        gates.forEach(g->g.release.countDown());if(service!=null)service.close();extraServices.forEach(ResumeGenerationService::close);
        if(resumes!=null)new TransactionTemplate(transactions).executeWithoutResult(s->{for(String owner:List.of(alice,bob,admin))resumes.deleteOwner(owner);});
        identity.remove();
    }
    void act(String owner){identity.set(new CurrentUser(owner,"fictional",owner.equals(admin)?"ADMIN":"STUDENT"));}
    static InputBasis basis(){return ResumePersistenceTest.basis();}
    GenerationPipeline.Result result(InputBasis basis){
        var document=ResumePersistenceTest.confirmed();return new GenerationPipeline.Result(document,new CandidateEnvelope.ValidationEvidence(
            CandidateEnvelope.ValidationResult.PASSED,ContractDigests.sha256(document),ContractDigests.sha256(basis.profile()),
            ContractDigests.sha256(basis.target()),"test-validator",clock.instant()));
    }
    String operation(){return "op-"+UUID.randomUUID();}
    MutationReceipt draft(){return workspace.create(new CreateRequest(operation(),"虚构 P4 简历"));}
    View request(MutationReceipt draft){return service.request(draft.resumeId(),new Request(operation(),basis().target().targetId()));}
    View terminal(View task)throws Exception{
        eventually(()->Set.of("SUCCEEDED","FAILED","SAVED_PDF_FAILED").contains(service.get(task.resumeId(),task.taskId()).status()));
        return service.get(task.resumeId(),task.taskId());
    }
    static void eventually(BooleanSupplier done)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(!done.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(20);
        assertThat(done.getAsBoolean()).as("Asynchronous completion within ten seconds").isTrue();
    }
    void error(int status,String code,Runnable action){assertThatThrownBy(action::run).isInstanceOfSatisfying(ResumeException.class,e->{assertThat(e.status()).isEqualTo(status);assertThat(e.code()).isEqualTo(code);});}
    long taskCount(){return jdbc.queryForObject("SELECT COUNT(*) FROM resume_generation WHERE owner_user_id=?",Long.class,alice);}
    Gate block(boolean validation){var gate=new Gate();gates.add(gate);behavior.set((basis,callback)->{if(validation)callback.run();gate.waitUntilReleased();if(!validation)callback.run();return result(basis);});return gate;}
    static class Gate{
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        void waitUntilReleased(){entered.countDown();boolean interrupted=false;while(true)try{release.await();break;}catch(InterruptedException e){interrupted=true;}if(interrupted)Thread.currentThread().interrupt();}
        void started()throws Exception{assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();}
    }

    @Test void savesExactFrozenBasisEvidenceAndAiVersionOnlyThenWaitsForPdf()throws Exception{
        pdfState.set("RUNNING");var task=request(draft());
        eventually(()->service.get(task.resumeId(),task.taskId()).exportId()!=null);
        var pending=service.get(task.resumeId(),task.taskId());
        assertThat(pending.status()).isEqualTo("PDF_PENDING");assertThat(pending.contentStatus()).isEqualTo("SAVED");assertThat(pending.pdfStatus()).isEqualTo("RUNNING");
        var saved=workspace.get(task.resumeId()).content();assertThat(saved.document()).isEqualTo(ResumePersistenceTest.confirmed());assertThat(saved.basis()).isEqualTo(basis());
        assertThat(resumes.findVersion(saved.versionId()).orElseThrow().origin()).isEqualTo("AI_GENERATED");
        var row=repository.find(task.taskId(),false).orElseThrow();assertThat(ContractJson.read(row.basisJson(),InputBasis.class)).isEqualTo(basis());
        assertThat(ContractJson.read(row.validationJson(),CandidateEnvelope.ValidationEvidence.class)).isEqualTo(result(basis()).validation());
        pdfState.set("SUCCEEDED");assertThat(terminal(task).status()).isEqualTo("SUCCEEDED");assertThat(modelCalls.get()).isEqualTo(1);
        service.close();service=start(resumes,new GenerationRepository(jdbc));assertThat(service.get(task.resumeId(),task.taskId()).status()).isEqualTo("SUCCEEDED");
    }
    @Test void sameOperationReturnsSameTaskAndChangedPayloadConflicts()throws Exception{
        var gate=block(false);var draft=draft();var command=new Request(operation(),"target-1");
        var first=service.request(draft.resumeId(),command);gate.started();var again=service.request(draft.resumeId(),command);
        assertThat(again.taskId()).isEqualTo(first.taskId());assertThat(taskCount()).isEqualTo(1);
        error(409,"IDEMPOTENCY_CONFLICT",()->service.request(draft.resumeId(),new Request(command.operationId(),"target-2")));
        gate.release.countDown();assertThat(terminal(first).status()).isEqualTo("SUCCEEDED");
        assertThat(service.request(draft.resumeId(),command).taskId()).isEqualTo(first.taskId());assertThat(modelCalls.get()).isEqualTo(1);
    }
    @Test void differentOperationCannotStartAnotherModelCallForSameEmptyDraft()throws Exception{
        var gate=block(false);var draft=draft();var first=request(draft);gate.started();String next=operation();
        error(409,"GENERATION_IN_PROGRESS",()->service.request(draft.resumeId(),new Request(next,"target-1")));
        assertThat(resumes.findOperation(alice,next)).isEmpty();assertThat(modelCalls.get()).isEqualTo(1);assertThat(taskCount()).isEqualTo(1);
        gate.release.countDown();assertThat(terminal(first).status()).isEqualTo("SUCCEEDED");
    }
    @Test void simultaneousSameOperationCreatesExactlyOneTask()throws Exception{
        var gate=block(false);var draft=draft();var request=new Request(operation(),"target-1");var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<View> call=()->{act(alice);start.await();try{return service.request(draft.resumeId(),request);}finally{identity.remove();}};
            var first=pool.submit(call);var second=pool.submit(call);start.countDown();
            var one=first.get(10,TimeUnit.SECONDS);var two=second.get(10,TimeUnit.SECONDS);
            assertThat(one.taskId()).isEqualTo(two.taskId());gate.started();assertThat(taskCount()).isEqualTo(1);
            gate.release.countDown();assertThat(terminal(one).status()).isEqualTo("SUCCEEDED");assertThat(modelCalls.get()).isEqualTo(1);
        }
    }
    @Test void stalePdfPollingCannotRegressSuccessfulTerminalState()throws Exception{
        var complete=terminal(request(draft()));assertThat(complete.status()).isEqualTo("SUCCEEDED");
        pdfState.set("RUNNING");var stale=service.get(complete.resumeId(),complete.taskId());
        assertThat(stale.status()).isEqualTo("SUCCEEDED");assertThat(stale.pdfStatus()).isEqualTo("SUCCEEDED");assertThat(stale.errorCode()).isNull();
        assertThat(repository.find(complete.taskId(),false).orElseThrow().status()).isEqualTo("SUCCEEDED");
    }
    @Test void unavailableDependenciesAndExistingSavedVersionNeverQueueOrReplace(){
        var draft=draft();when(pipeline.capabilities()).thenReturn(new GenerationPipeline.Capabilities(false,true,false,false,List.of("unavailable")));
        error(503,"GENERATION_DEPENDENCY_NOT_READY",()->request(draft));assertThat(taskCount()).isZero();
        var saved=workspace.save(draft.resumeId(),new SaveRequest(operation(),null,null,ResumePersistenceTest.manual("手工正文")));
        error(409,"GENERATION_REQUIRES_EMPTY_RESUME",()->request(draft));assertThat(workspace.get(draft.resumeId()).content().revision()).isEqualTo(saved.revision());verify(pipeline,never()).generate(any(),any());
    }
    @Test void invalidValidationHashNeverCreatesFormalContent()throws Exception{
        behavior.set((basis,callback)->{callback.run();var good=result(basis);return new GenerationPipeline.Result(good.document(),new CandidateEnvelope.ValidationEvidence(
            CandidateEnvelope.ValidationResult.PASSED,"0".repeat(64),good.validation().profileSha256(),good.validation().targetSha256(),"test-validator",clock.instant()));});
        var draft=draft();var failed=terminal(request(draft));assertThat(failed.status()).isEqualTo("FAILED");assertThat(failed.errorCode()).isEqualTo("VALIDATION_INVALID");
        assertThat(workspace.get(draft.resumeId()).content()).isNull();assertThat(resumes.listVersions(draft.resumeId())).isEmpty();verifyNoInteractions(pdf);
    }
    @Test void modelFailureAllowsNewOperationRetryButSameOperationDoesNotRerun()throws Exception{
        behavior.set((basis,callback)->{throw new ResumeException(503,"AI_UNAVAILABLE","Provider unavailable");});var draft=draft();var command=new Request(operation(),"target-1");
        var failed=terminal(service.request(draft.resumeId(),command));assertThat(failed.errorCode()).isEqualTo("AI_UNAVAILABLE");
        behavior.set((basis,callback)->{callback.run();return result(basis);});
        assertThat(service.request(draft.resumeId(),command).taskId()).isEqualTo(failed.taskId());assertThat(modelCalls.get()).isEqualTo(1);
        var retried=terminal(request(draft));assertThat(retried.status()).isEqualTo("SUCCEEDED");assertThat(retried.taskId()).isNotEqualTo(failed.taskId());assertThat(modelCalls.get()).isEqualTo(2);
    }
    @Test void manualSaveWhileModelRunsWinsWithoutLateOverwrite()throws Exception{
        var gate=block(false);var draft=draft();var task=request(draft);gate.started();
        var saved=workspace.save(draft.resumeId(),new SaveRequest(operation(),null,null,ResumePersistenceTest.manual("正在生成时手工保存")));
        gate.release.countDown();assertThat(terminal(task).status()).isEqualTo("FAILED");
        assertThat(workspace.get(draft.resumeId()).content().revision()).isEqualTo(saved.revision());assertThat(resumes.listVersions(draft.resumeId())).hasSize(1);verifyNoInteractions(pdf);
    }
    @Test void deleteCancelsAndPurgesFrozenBasisEvenIfProviderIgnoresInterrupt()throws Exception{
        var gate=block(true);var draft=draft();var task=request(draft);gate.started();
        workspace.delete(draft.resumeId(),new DeleteRequest(operation(),null,null));assertThat(repository.find(task.taskId(),false)).isEmpty();
        gate.release.countDown();eventually(()->service.cancelResume(draft.resumeId()));
        assertThat(resumes.listVersions(draft.resumeId())).isEmpty();error(404,"RESOURCE_NOT_FOUND",()->service.get(draft.resumeId(),task.taskId()));verifyNoInteractions(pdf);
    }
    @Test void accountFreezeBeforePublicationPreventsFormalSave()throws Exception{
        var gate=block(true);var draft=draft();var task=request(draft);gate.started();disabled.add(alice);gate.release.countDown();
        eventually(()->((Map<?,?>)ReflectionTestUtils.getField(service,"work")).isEmpty());assertThat(workspace.get(draft.resumeId()).content()).isNull();
        disabled.remove(alice);assertThat(terminal(task).status()).isEqualTo("FAILED");verifyNoInteractions(pdf);
    }
    @Test void pdfOverflowKeepsAiContentAndReportsIndependentFailure()throws Exception{
        pdfState.set("FAILED");var task=terminal(request(draft()));assertThat(task.status()).isEqualTo("SAVED_PDF_FAILED");
        assertThat(task.contentStatus()).isEqualTo("SAVED");assertThat(task.pdfStatus()).isEqualTo("FAILED");assertThat(task.errorCode()).isEqualTo("OVERFLOW");
        assertThat(task.exportId()).isNotBlank();assertThat(workspace.get(task.resumeId()).content().revision()).isEqualTo(task.revision());assertThat(resumes.listVersions(task.resumeId())).hasSize(1);
    }
    @Test void crossOwnerAndAdminCannotReadOrGenerateAnotherUsersResume()throws Exception{
        var task=terminal(request(draft()));
        for(String owner:List.of(bob,admin)){act(owner);error(404,"RESOURCE_NOT_FOUND",()->service.get(task.resumeId(),task.taskId()));error(404,"RESOURCE_NOT_FOUND",()->service.request(task.resumeId(),new Request(operation(),"target-1")));}
        act(alice);assertThat(modelCalls.get()).isEqualTo(1);
    }
    @Test void boundedCapacityRejectsSeventhAndDoesNotPersistAnOperation()throws Exception{
        var gate=block(false);var tasks=new ArrayList<View>();for(int i=0;i<6;i++)tasks.add(request(draft()));gate.started();
        var seventh=draft();String op=operation();error(503,"BUSY",()->service.request(seventh.resumeId(),new Request(op,"target-1")));
        assertThat(taskCount()).isEqualTo(6);assertThat(resumes.findOperation(alice,op)).isEmpty();eventually(()->modelCalls.get()==2);
        gate.release.countDown();for(var task:tasks)assertThat(terminal(task).status()).isEqualTo("SUCCEEDED");
    }
    @Test void validationTimeoutFailsClosedAndLateResultCannotPublish()throws Exception{
        ReflectionTestUtils.setField(service,"timeoutSeconds",1L);var gate=block(true);var draft=draft();var task=request(draft);gate.started();
        var failed=terminal(task);assertThat(failed.errorCode()).isEqualTo("GENERATION_TIMEOUT");assertThat(workspace.get(draft.resumeId()).content()).isNull();
        assertThat(service.cancelResume(draft.resumeId())).as("Uncooperative provider keeps its slot until it actually exits").isFalse();
        gate.release.countDown();eventually(()->service.cancelResume(draft.resumeId()));assertThat(resumes.listVersions(draft.resumeId())).isEmpty();verifyNoInteractions(pdf);
    }
    @Test void queuedDeadlineExpiresEvenWhenBothValidatorsIgnoreInterrupts()throws Exception{
        ReflectionTestUtils.setField(service,"timeoutSeconds",1L);var gate=block(true);
        var first=request(draft());var second=request(draft());eventually(()->modelCalls.get()==2);
        var queued=request(draft());assertThat(queued.status()).isEqualTo("QUEUED");
        for(var task:List.of(first,second,queued)){
            var failed=terminal(task);assertThat(failed.errorCode()).isEqualTo("GENERATION_TIMEOUT");
            assertThat(failed.contentStatus()).isEqualTo("NOT_SAVED");assertThat(workspace.get(task.resumeId()).content()).isNull();
        }
        assertThat(modelCalls.get()).as("Expired queued request must never reach model or validator").isEqualTo(2);
        assertThat(service.cancelResume(queued.resumeId())).isTrue();
        assertThat(service.cancelResume(first.resumeId())).isFalse();assertThat(service.cancelResume(second.resumeId())).isFalse();
        gate.release.countDown();eventually(()->service.cancelOwner(alice));
        assertThat(modelCalls.get()).isEqualTo(2);verifyNoInteractions(pdf);
    }
    @Test void deadlineDuringSubmissionDoesNotLeakExpiredQueuedCapacity()throws Exception{
        var submission=new Gate();gates.add(submission);var submissions=new AtomicInteger();
        var delayedExecutor=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"test-generation-submit");t.setDaemon(true);return t;}){
            @Override public void execute(Runnable work){if(submissions.incrementAndGet()==3)submission.waitUntilReleased();super.execute(work);}
        };
        ((ThreadPoolExecutor)ReflectionTestUtils.getField(service,"executor")).shutdownNow();
        ReflectionTestUtils.setField(service,"executor",delayedExecutor);
        ReflectionTestUtils.setField(service,"timeoutSeconds",1L);var providers=block(true);
        var first=request(draft());var second=request(draft());eventually(()->modelCalls.get()==2);var thirdDraft=draft();
        try(var requestThread=Executors.newSingleThreadExecutor()){
            var pending=requestThread.submit(()->{act(alice);try{return request(thirdDraft);}finally{identity.remove();}});
            submission.started();Thread.sleep(1300);submission.release.countDown();
            var third=pending.get(10,TimeUnit.SECONDS);
            for(var task:List.of(first,second,third))assertThat(terminal(task).errorCode()).isEqualTo("GENERATION_TIMEOUT");
            assertThat(modelCalls.get()).isEqualTo(2);
            ReflectionTestUtils.setField(service,"timeoutSeconds",90L);
            // Two uncooperative providers still retain their slots; all four queue slots must be free.
            for(int i=0;i<4;i++)assertThat(request(draft()).status()).isEqualTo("QUEUED");
            assertThat(modelCalls.get()).isEqualTo(2);
        }finally{submission.release.countDown();providers.release.countDown();}
    }
    @Test void expiringOldTaskCannotInterruptAReusedWorker()throws Exception{
        var interruption=new Gate();gates.add(interruption);var delayOnce=new AtomicBoolean(true);
        var singleWorker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4),r->{
            var thread=new Thread(r,"test-generation-interrupt"){
                @Override public void interrupt(){if(delayOnce.compareAndSet(true,false))interruption.waitUntilReleased();super.interrupt();}
            };thread.setDaemon(true);return thread;
        });
        ((ThreadPoolExecutor)ReflectionTestUtils.getField(service,"executor")).shutdownNow();ReflectionTestUtils.setField(service,"executor",singleWorker);
        var firstProvider=new Gate();gates.add(firstProvider);var nextProvider=new Gate();gates.add(nextProvider);
        behavior.set((basis,callback)->{if(modelCalls.get()==1)firstProvider.waitUntilReleased();else nextProvider.waitUntilReleased();callback.run();return result(basis);});
        ReflectionTestUtils.setField(service,"timeoutSeconds",1L);var first=request(draft());firstProvider.started();
        ReflectionTestUtils.setField(service,"timeoutSeconds",90L);var next=request(draft());
        interruption.started();firstProvider.release.countDown();
        eventually(()->repository.find(first.taskId(),false).orElseThrow().status().equals("FAILED"));
        Thread.sleep(150);interruption.release.countDown();nextProvider.started();nextProvider.release.countDown();
        assertThat(terminal(first).errorCode()).isEqualTo("GENERATION_TIMEOUT");
        assertThat(terminal(next).status()).isEqualTo("SUCCEEDED");assertThat(modelCalls.get()).isEqualTo(2);
    }
    @Test void newCoordinatorFailsInterruptedTasksWithoutCallingModel(){
        service.close();var draft=draft();String task=UUID.randomUUID().toString();
        new TransactionTemplate(transactions).executeWithoutResult(s->repository.insert(new Row(task,alice,draft.resumeId(),"target-1",ContractJson.write(basis()),null,
            "VALIDATING",null,null,null,null,"terminated-process",clock.instant(),clock.instant())));
        service=start(resumes,new GenerationRepository(jdbc));var recovered=service.get(draft.resumeId(),task);
        assertThat(recovered.status()).isEqualTo("FAILED");assertThat(recovered.errorCode()).isEqualTo("WORKER_INTERRUPTED");assertThat(modelCalls.get()).isZero();assertThat(workspace.get(draft.resumeId()).content()).isNull();
    }
    @Test void secondCoordinatorCannotTakeLiveWorkOrRecoverIt()throws Exception{
        var gate=block(false);var live=request(draft());gate.started();var second=start(resumes,new GenerationRepository(jdbc));extraServices.add(second);
        var another=draft();error(503,"WORKER_UNAVAILABLE",()->second.request(another.resumeId(),new Request(operation(),"target-1")));
        assertThat(second.get(live.resumeId(),live.taskId()).status()).isEqualTo("GENERATING");gate.release.countDown();assertThat(terminal(live).status()).isEqualTo("SUCCEEDED");
    }
    @Test void revisionInsertFailureRollsBackVersionRevisionAndCurrentPointers()throws Exception{
        service.close();var failing=new ResumeRepository(jdbc){@Override public void insertRevision(RevisionRow row){super.insertRevision(row);throw new IllegalStateException("Injected transaction failure");}};
        service=start(failing,new GenerationRepository(jdbc));var draft=draft();var task=terminal(request(draft));assertThat(task.status()).isEqualTo("FAILED");
        assertThat(workspace.get(draft.resumeId()).content()).isNull();assertThat(resumes.listVersions(draft.resumeId())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_revision r JOIN resume_version v ON r.version_id=v.version_id WHERE v.resume_id=?",Long.class,draft.resumeId())).isZero();verifyNoInteractions(pdf);
    }
}
