package com.jobassistant.modules.account;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.deletion.*;
import com.jobassistant.modules.account.continuation.repository.JdbcContinuationRepository;
import com.jobassistant.modules.account.continuation.service.ContinuationCleanupService;
import com.jobassistant.modules.account.repository.JdbcAccountRepository;
import com.jobassistant.modules.account.service.AuthenticationService;
import com.jobassistant.modules.account.service.AccountException;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real isolated H2 transactions with explicitly fake participant ports; no administrator rows or live deletion. */
class AccountDeletionTest {
    private HikariDataSource source;
    private JdbcTemplate jdbc;
    private JdbcDeletionRepository repository;
    private AccountApi identities;
    private DeletionContextAuthority authority;
    private DeletionService service;
    private DeletionWorker worker;
    private MutableClock clock;
    private DeletionProperties properties;
    private ObjectProvider<PlatformTransactionManager> managers;
    private ObjectProvider<AccountContinuationCleanup> references;
    private final List<FakeParticipant> participants=new ArrayList<>();
    private final List<String> calls=new CopyOnWriteArrayList<>();
    private final Map<String,List<String>> sourceScopes=new java.util.concurrent.ConcurrentHashMap<>();
    private String userId;
    private boolean failReferences;
    private boolean inspectGuestSources;

    @BeforeEach void setup() {
        source=new HikariDataSource();
        source.setJdbcUrl("jdbc:h2:mem:deletion_"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        source.setUsername("sa"); source.setPassword(""); source.setMaximumPoolSize(4); source.setMinimumIdle(1);
        Flyway.configure().dataSource(source).locations("classpath:db/migration/account").load().migrate();
        jdbc=new JdbcTemplate(source); repository=new JdbcDeletionRepository(JdbcClient.create(source));
        clock=new MutableClock(); authority=new DeletionContextAuthority(repository,clock);
        properties=new DeletionProperties(false,Duration.ofSeconds(2),Duration.ofMillis(500),Duration.ofMillis(10),2);
        identities=mock(AccountApi.class);
        when(identities.currentUser()).thenReturn(new CurrentUser("trusted_admin_actor","operator","ADMIN"));
        managers=mock(ObjectProvider.class);
        when(managers.getIfUnique()).thenReturn(new DataSourceTransactionManager(source));
        references=mock(ObjectProvider.class);
        when(references.getIfUnique()).thenReturn(context->{
            authority.lockForWrite(context,"account",DeletionPhase.FINALIZE);
            jdbc.update("DELETE FROM account_delete_reference_fixture WHERE user_id=?",context.targetUserId());
            if (failReferences) throw new IllegalStateException("private internal cleanup failure");
        });
        for (String module:DeletionRegistry.MODULES) participants.add(new FakeParticipant(module));
        service=createService(new ArrayList<>(participants));
        worker=new DeletionWorker(service,new DeletionRegistry(new ArrayList<>(participants),references),authority,properties);
        userId=UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO account_user(id,username,username_normalized,password_hash,role,status,auth_version,row_version,created_at,updated_at)
            VALUES (?,'student_one','student_one','{argon2}fictional_hash','STUDENT','ACTIVE',1,1,?,?)
            """,userId,Timestamp.from(clock.instant()),Timestamp.from(clock.instant()));
        jdbc.execute("CREATE TABLE account_delete_reference_fixture(user_id VARCHAR(36) PRIMARY KEY)");
        jdbc.update("INSERT INTO account_delete_reference_fixture VALUES (?)",userId);
    }
    @AfterEach void cleanup() { if (worker!=null) worker.stop(); if (source!=null) source.close(); }
    private DeletionService createService(List<AccountDeletionParticipant> entries) {
        return new DeletionService(identities,repository,new DeletionRegistry(entries,references),authority,managers,properties,clock);
    }
    private DeletionModels.JobView submit() { return service.submit(userId,"student_one",1L); }
    private void drain() { for (int count=0;count<20&&worker.runNext();count++) { } }
    private String status() { return jdbc.queryForObject("SELECT status FROM account_user WHERE id=?",String.class,userId); }
    private long version(String column) { return jdbc.queryForObject("SELECT "+column+" FROM account_user WHERE id=?",Long.class,userId); }

    @Test void missingParticipantsBlockAcceptanceWithoutRevokingTheAccount() {
        var blocked=createService(List.of());
        assertThat(blocked.preview(userId).canDelete()).isFalse();
        assertThat(blocked.preview(userId).blockReason()).isEqualTo("DEPENDENCY_NOT_READY");
        assertThatThrownBy(()->blocked.submit(userId,"student_one",1L)).isInstanceOf(AccountException.class)
            .satisfies(error->assertThat(((AccountException)error).code()).isEqualTo("DEPENDENCY_NOT_READY"));
        assertThat(status()).isEqualTo("ACTIVE"); assertThat(version("auth_version")).isEqualTo(1);
        assertThat(repository.countJobs()).isZero();
    }
    @Test void missingAReferenceCleanupOrNotReadyProviderAlsoBlocksAcceptance() {
        when(references.getIfUnique()).thenReturn(null);
        assertThat(service.preview(userId).canDelete()).isFalse();
        assertThatThrownBy(this::submit).isInstanceOf(AccountException.class);
        assertThat(status()).isEqualTo("ACTIVE");
    }
    @Test void exactUsernameVersionAndAdministratorChecksPrecedeDestruction() {
        assertThatThrownBy(()->service.submit(userId,"wrong_username",1L)).isInstanceOf(AccountException.class)
            .satisfies(error->assertThat(((AccountException)error).code()).isEqualTo("VALIDATION_FAILED"));
        assertThatThrownBy(()->service.submit(userId,"student_one",2L)).isInstanceOf(AccountException.class)
            .satisfies(error->assertThat(((AccountException)error).code()).isEqualTo("REVISION_CONFLICT"));
        when(identities.currentUser()).thenReturn(new CurrentUser(userId,"student_one","STUDENT"));
        assertThatThrownBy(this::submit).isInstanceOf(AccountException.class)
            .satisfies(error->assertThat(((AccountException)error).code()).isEqualTo("FORBIDDEN"));
        when(identities.currentUser()).thenReturn(new CurrentUser(userId,"operator","ADMIN"));
        assertThatThrownBy(this::submit).isInstanceOf(AccountException.class);
        assertThat(status()).isEqualTo("ACTIVE"); assertThat(repository.countJobs()).isZero();
    }
    @Test void acceptanceIsAtomicIdempotentAndCreatesExactlyEightDurableSteps() {
        var first=submit(); var duplicate=submit();
        assertThat(duplicate.jobId()).isEqualTo(first.jobId()); assertThat(status()).isEqualTo("DELETING");
        assertThat(version("auth_version")).isEqualTo(2); assertThat(version("row_version")).isEqualTo(2);
        assertThat(repository.countJobs()).isEqualTo(1); assertThat(first.steps()).hasSize(8);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_deletion_audit",Integer.class)).isEqualTo(1);
        assertThat(service.list(1,1).items()).hasSize(1); assertThat(service.list(2,1).items()).isEmpty();
        assertThat(service.preview(userId).existingJobId()).isEqualTo(first.jobId());
    }
    @Test void admissionAuditFailureRollsBackBothAccountAndJob() {
        jdbc.execute("ALTER TABLE account_deletion_audit ADD CONSTRAINT reject_submit CHECK (action <> 'SUBMITTED')");
        assertThatThrownBy(this::submit).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(status()).isEqualTo("ACTIVE"); assertThat(version("auth_version")).isEqualTo(1);
        assertThat(repository.countJobs()).isZero();
    }
    @Test void allPreparationsFinishBeforeCleanupThenAIdentityAndReferencesAreErased() {
        jdbc.update("UPDATE account_user SET avatar_png=? WHERE id=?", new byte[] { 1, 2, 3 }, userId);
        var job=submit();
        jdbc.update("""
            INSERT INTO account_guest(id,token_hash,status,expires_at,bound_user_id,row_version,created_at)
            VALUES (? ,?,'BOUND',?,?,1,?)
            """,UUID.randomUUID().toString(),"0".repeat(64),Timestamp.from(clock.instant().plusSeconds(60)),userId,Timestamp.from(clock.instant()));
        drain(); var result=service.get(job.jobId());
        assertThat(result.state()).isEqualTo("COMPLETED"); assertThat(result.accountStatus()).isEqualTo("DELETED");
        assertThat(result.steps()).allSatisfy(step->assertThat(step.state()).isEqualTo("COMPLETED"));
        assertThat(calls.subList(0,4)).allSatisfy(call->assertThat(call).endsWith(":PREPARE"));
        assertThat(calls.subList(4,8)).allSatisfy(call->assertThat(call).endsWith(":CLEANUP"));
        var identity=jdbc.queryForMap("SELECT username,username_normalized,password_hash,avatar_png FROM account_user WHERE id=?",userId);
        assertThat(identity.values()).allMatch(Objects::isNull);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest WHERE bound_user_id=?",Integer.class,userId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_delete_reference_fixture",Integer.class)).isZero();
        assertThat(repository.countJobs()).isEqualTo(1); assertThat(result.completedAt()).isNotNull();
        assertThat(worker.runNext()).isFalse(); assertThatThrownBy(()->service.retry(job.jobId())).isInstanceOf(AccountException.class);
    }
    @Test void applicationsRemainPrivateUntilFinalizationAndOtherOwnersAreUnaffected() {
        String other = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO account_user(id,username,username_normalized,password_hash,role,status,auth_version,row_version,created_at,updated_at)
            VALUES (?,'another_owner','another_owner','TEST_ONLY','STUDENT','ACTIVE',1,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
            """, other);
        for (String owner : List.of(userId, other)) {
            jdbc.update("""
                INSERT INTO account_job_application(id,owner_id,request_id,request_hash,company,position_name,stage,note,
                    row_version,created_at_ms,updated_at_ms)
                VALUES (?,?,?,?,'account-owned company','developer','INTERVIEW','private note',1,1,1)
                """, UUID.randomUUID().toString(), owner, UUID.randomUUID().toString(), "a".repeat(64));
        }
        assertThat(service.preview(userId).impactCategories()).contains("JOB_APPLICATIONS");
        submit();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_job_application", Integer.class)).isEqualTo(2);
        drain();
        assertThat(status()).isEqualTo("DELETED");
        assertThat(jdbc.queryForList("SELECT owner_id FROM account_job_application", String.class)).containsExactly(other);
    }
    @Test void failedPreparePreventsCleanupAndManualRetryDoesNotReplayCompletedPreparations() {
        FakeParticipant failed=participants.stream().filter(p->p.module.equals("aitools")).findFirst().orElseThrow();
        failed.prepare=context->new DeletionParticipantResult(DeletionParticipantResult.State.RETRY_REQUIRED,"private/path with material",true);
        var job=submit(); drain(); assertThat(calls).noneMatch(call->call.endsWith(":CLEANUP"));
        clock.advance(Duration.ofMillis(10)); drain();
        assertThat(service.get(job.jobId()).retryAllowed()).isTrue();
        assertThat(service.get(job.jobId()).steps()).anySatisfy(step->assertThat(step.errorCode()).isEqualTo("PARTICIPANT_FAILED"));
        failed.prepare=context->DeletionParticipantResult.completed();
        service.retry(job.jobId()); drain();
        assertThat(service.get(job.jobId()).state()).isEqualTo("COMPLETED");
        assertThat(Collections.frequency(calls,"jobs:PREPARE")).isEqualTo(1);
        assertThat(Collections.frequency(calls,"profile:PREPARE")).isEqualTo(1);
        assertThat(Collections.frequency(calls,"resume:PREPARE")).isEqualTo(1);
        assertThat(Collections.frequency(calls,"aitools:PREPARE")).isEqualTo(3);
    }
    @Test void nonRetryableFailureCannotBeResetByAdministrator() {
        participants.getFirst().prepare=context->new DeletionParticipantResult(DeletionParticipantResult.State.RETRY_REQUIRED,"MANUAL_INTERVENTION",false);
        participants.stream().filter(p->p.module.equals("aitools")).findFirst().orElseThrow().prepare=
            context->new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS,null,true);
        var job=submit(); drain(); assertThat(service.get(job.jobId()).retryAllowed()).isFalse();
        assertThatThrownBy(()->service.retry(job.jobId())).isInstanceOf(AccountException.class);
        assertThat(status()).isEqualTo("DELETING"); assertThat(calls).noneMatch(call->call.endsWith(":CLEANUP"));
    }
    @Test void lostLeaseCanBeReclaimedButLateExecutorCannotWriteAResult() {
        submit(); var old=service.claimNext(); var context=authority.issue(old);
        authority.requireValid(context,old.module(),old.phase());
        clock.advance(Duration.ofSeconds(3)); var fresh=service.claimNext();
        assertThat(fresh.module()).isEqualTo(old.module()); assertThat(fresh.claimToken()).isNotEqualTo(old.claimToken());
        assertThat(service.finish(old,DeletionParticipantResult.completed())).isFalse();
        assertThatThrownBy(()->authority.requireValid(context,old.module(),old.phase())).isInstanceOf(AccountException.class);
        assertThat(service.finish(fresh,DeletionParticipantResult.completed())).isTrue();
    }
    @Test void forgedWrongScopeAndPreRestartGrantsAreRejectedAndWriteRequiresTransaction() {
        submit(); var claim=service.claimNext(); var context=authority.issue(claim);
        var forged=new DeletionTaskContext.Issuer().issue(claim.jobId(),claim.targetUserId(),claim.module(),claim.phase(),claim.claimToken(),claim.rowVersion(),claim.leaseUntil());
        assertThatThrownBy(()->authority.requireValid(forged,claim.module(),claim.phase())).isInstanceOf(AccountException.class);
        assertThatThrownBy(()->authority.requireValid(context,"other_module",claim.phase())).isInstanceOf(AccountException.class);
        assertThatThrownBy(()->new DeletionContextAuthority(repository,clock).requireValid(context,claim.module(),claim.phase())).isInstanceOf(AccountException.class);
        assertThatThrownBy(()->authority.lockForWrite(context,claim.module(),claim.phase())).isInstanceOf(AccountException.class);
        new TransactionTemplate(managers.getIfUnique()).execute(ignored->{authority.lockForWrite(context,claim.module(),claim.phase());return null;});
        assertThat(context.toString()).doesNotContain(claim.claimToken());
    }
    @Test void participantTransactionThatOutlivesItsGrantCannotCommitWrites() {
        submit(); var claim=service.claimNext(); var context=authority.issue(claim);
        assertThatThrownBy(()->new TransactionTemplate(managers.getIfUnique()).execute(ignored->{
            authority.lockForWrite(context,claim.module(),claim.phase());
            jdbc.update("DELETE FROM account_delete_reference_fixture WHERE user_id=?",userId);
            clock.advance(Duration.ofSeconds(3)); return null;
        })).isInstanceOf(AccountException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_delete_reference_fixture",Integer.class)).isEqualTo(1);
    }
    @Test void inProgressAndTimeoutNeverCountAsCompletedPreparation() {
        var pending=participants.stream().filter(p->p.module.equals("aitools")).findFirst().orElseThrow();
        pending.prepare=context->new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS,null,true);
        var job=submit(); drain();
        assertThat(service.get(job.jobId()).steps()).anySatisfy(step->assertThat(step.state()).isEqualTo("IN_PROGRESS"));
        assertThat(calls).noneMatch(call->call.endsWith(":CLEANUP")); assertThat(status()).isEqualTo("DELETING");
    }
    @Test void finalizationFailureRollsBackAReferencesAndRetriesOnlyFinalization() {
        failReferences=true; var job=submit(); drain();
        assertThat(service.get(job.jobId()).state()).isEqualTo("RETRY_REQUIRED");
        assertThat(service.get(job.jobId()).errorCode()).isEqualTo("ACCOUNT_FINALIZATION_FAILED");
        assertThat(status()).isEqualTo("DELETING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_delete_reference_fixture",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM account_user WHERE id=?",String.class,userId)).isNotNull();
        failReferences=false; service.retry(job.jobId()); drain();
        assertThat(service.get(job.jobId()).state()).isEqualTo("COMPLETED"); assertThat(calls).hasSize(8);
    }
    @Test void timedOutParticipantCannotUseItsOldGrantEvenBeforeTheLeaseDeadline() {
        var captured=new AtomicReference<DeletionTaskContext>();
        var blocked=participants.stream().filter(p->p.module.equals("aitools")).findFirst().orElseThrow();
        blocked.prepare=context->{
            captured.set(context);
            try { Thread.sleep(2000); } catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); }
            return DeletionParticipantResult.completed();
        };
        var job=submit(); worker.runNext();
        assertThat(service.get(job.jobId()).steps()).anySatisfy(step->assertThat(step.errorCode()).isEqualTo("PARTICIPANT_TIMEOUT"));
        assertThat(status()).isEqualTo("DELETING");
        assertThatThrownBy(()->authority.requireValid(captured.get(),"aitools",DeletionPhase.PREPARE)).isInstanceOf(AccountException.class);
    }
    @Test void oldUsernameCanBeRegisteredAgainWithoutRebindingTheOldDeletionJob() {
        var job=submit(); drain();
        var encoder=new org.springframework.security.crypto.password.DelegatingPasswordEncoder("argon2",Map.of("argon2",
            new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16,32,1,19*1024,2)));
        var authentication=new AuthenticationService(new JdbcAccountRepository(JdbcClient.create(source)),encoder);
        var newUser=authentication.register("student_one","fictional secure password");
        assertThat(newUser.userId()).isNotEqualTo(userId);
        assertThat(repository.account(newUser.userId(),false).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(service.get(job.jobId()).targetUserId()).isEqualTo(userId);
        assertThat(service.submit(userId,"student_one",1L).state()).isEqualTo("COMPLETED");
        assertThat(repository.account(newUser.userId(),false).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(repository.jobForTarget(newUser.userId())).isEmpty();
    }
    @Test void realP3CleanupRemovesOwnedReferencesAndFencesLateResultsWithoutTouchingOthers() {
        String guest=UUID.randomUUID().toString(),intent=UUID.randomUUID().toString(),transfer=UUID.randomUUID().toString();
        String token=UUID.randomUUID().toString(); Timestamp now=Timestamp.from(clock.instant()),expiry=Timestamp.from(clock.instant().plusSeconds(60));
        jdbc.update("INSERT INTO account_guest(id,token_hash,status,expires_at,bound_user_id,row_version,created_at) VALUES (?,?,'BOUND',?,?,1,?)",
            guest,"1".repeat(64),expiry,userId,now);
        jdbc.update("""
            INSERT INTO account_flow_intent(id,source_kind,source_guest_id,user_id,route_name,action_name,draft_id,draft_revision,
                target_id,target_revision,target_display_name,context_version,transfer_id,expires_at,created_at)
            VALUES (?,'GUEST',?,NULL,'ResumeEditorPage','GENERATE_RESUME','draft_fixture','r1','target_fixture','r1','fictional role',1,?,?,?)
            """,intent,guest,transfer,expiry,now);
        jdbc.update("INSERT INTO account_target_continuation(intent_id,context_version,state,lease_token,lease_until) VALUES (?,1,'RUNNING',?,?)",intent,token,expiry);
        jdbc.update("""
            INSERT INTO account_transfer_job(id,source_guest_id,target_user_id,draft_id,draft_revision,state,lease_token,lease_until)
            VALUES (?,?,?,'draft_fixture','r1','RUNNING',?,?)
            """,transfer,guest,userId,token,expiry);
        jdbc.update("""
            INSERT INTO account_flow_intent(id,source_kind,user_id,route_name,action_name,draft_id,draft_revision,target_id,target_revision,
                target_display_name,context_version,expires_at,created_at)
            VALUES (?,'USER','unrelated_owner','ResumeEditorPage','GENERATE_RESUME','other_draft','r1','other_target','r1','other role',1,?,?)
            """,UUID.randomUUID().toString(),expiry,now);
        var stores=mock(ObjectProvider.class);
        var store=new JdbcContinuationRepository(JdbcClient.create(source));
        when(stores.getIfAvailable()).thenReturn(store);
        when(references.getIfUnique()).thenReturn(new ContinuationCleanupService(authority,stores));
        var job=submit(); drain();
        assertThat(service.get(job.jobId()).state()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_flow_intent",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_target_continuation",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest",Integer.class)).isZero();
        var profileResult=new ContinuationMetadata.ProfileApplyResult(ContinuationMetadata.ProfileApplyState.COMPLETED,
            new ContinuationMetadata.ProfileReference("late_fixture","r2"),null);
        assertThat(store.applied(transfer,token,profileResult,clock.instant())).isFalse();
        var targetResult=new ContinuationMetadata.TargetContinuationResult(ContinuationMetadata.TargetResultState.READY,
            new ContinuationMetadata.TargetReference("late_fixture","r2","late fictional role"),null);
        assertThat(store.targetFinished(intent,1,token,targetResult,clock.instant())).isFalse();
    }
    @Test void taskResponsesContainNoClaimTokensHashesOrPrivatePayloadFields() {
        var job=submit(); service.claimNext(); var view=service.get(job.jobId());
        var names=Arrays.stream(view.getClass().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
        assertThat(names).doesNotContain("claimToken","leaseUntil","passwordHash","username","signature","references");
        assertThat(view.toString()).doesNotContain("fictional_hash",repository.steps(job.jobId()).getFirst().claimToken());
    }
    @Test void signedGuestSourceMetadataIncludesAllHistoricalBindingsAndExcludesOtherOwners() {
        String first=seedBoundGuest(userId,"BOUND",false,"2"),expired=seedBoundGuest(userId,"REVOKED",true,"3");
        String unrelated=seedBoundGuest("unrelated_owner","BOUND",false,"4");
        submit(); var claim=service.claimNext(); var context=authority.issue(claim);
        var result=new TransactionTemplate(managers.getIfUnique()).execute(ignored->authority.sourceGuestIds(context,claim.module()));
        assertThat(result).containsExactlyInAnyOrder(first,expired).doesNotContain(unrelated);
        assertThatThrownBy(()->result.add("injected")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(result).allMatch(id->id.length()==36);
    }
    @Test void guestSourceMetadataRejectsForgedExpiredWrongModuleNoTransactionAndFinalizationGrants() {
        seedBoundGuest(userId,"BOUND",false,"5"); submit(); var claim=service.claimNext(); var context=authority.issue(claim);
        var transaction=new TransactionTemplate(managers.getIfUnique());
        var forged=new DeletionTaskContext.Issuer().issue(claim.jobId(),claim.targetUserId(),claim.module(),claim.phase(),claim.claimToken(),claim.rowVersion(),claim.leaseUntil());
        assertThatThrownBy(()->authority.sourceGuestIds(context,claim.module())).isInstanceOf(AccountException.class);
        assertThatThrownBy(()->transaction.execute(ignored->authority.sourceGuestIds(forged,claim.module()))).isInstanceOf(AccountException.class);
        assertThatThrownBy(()->transaction.execute(ignored->authority.sourceGuestIds(context,"profile"))).isInstanceOf(AccountException.class);
        clock.advance(Duration.ofSeconds(3));
        assertThatThrownBy(()->transaction.execute(ignored->authority.sourceGuestIds(context,claim.module()))).isInstanceOf(AccountException.class);
        // Complete only A test metadata to obtain a genuine FINALIZE lease; never run live business cleanup.
        var recovered=service.claimNext(); service.finish(recovered,DeletionParticipantResult.completed());
        DeletionModels.Claim finalizer;
        while (true) {
            finalizer=service.claimNext();
            if(finalizer.phase()==DeletionPhase.FINALIZE) break;
            service.finish(finalizer,DeletionParticipantResult.completed());
        }
        var finalContext=authority.issue(finalizer);
        assertThatThrownBy(()->transaction.execute(ignored->authority.sourceGuestIds(finalContext,"aitools"))).isInstanceOf(AccountException.class);
        assertThat(status()).isEqualTo("DELETING");
    }
    @Test void everyParticipantReceivesTheFullBoundSourceClosureBeforeAFinalization() {
        String first=seedBoundGuest(userId,"BOUND",false,"6"),second=seedBoundGuest(userId,"BOUND",true,"7");
        String unrelated=seedBoundGuest("unrelated_owner","BOUND",false,"8"); inspectGuestSources=true;
        var job=submit(); drain(); assertThat(service.get(job.jobId()).state()).isEqualTo("COMPLETED");
        assertThat(sourceScopes).hasSize(8);
        sourceScopes.values().forEach(ids->assertThat(ids).containsExactlyInAnyOrder(first,second).doesNotContain(unrelated));
        assertThat(jdbc.queryForList("SELECT id FROM account_guest",String.class)).containsExactly(unrelated);
    }
    private String seedBoundGuest(String owner,String state,boolean expired,String hashDigit) {
        String id=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO account_guest(id,token_hash,status,expires_at,bound_user_id,row_version,created_at) VALUES (?,?,?,?,?,1,?)",
            id,hashDigit.repeat(64),state,Timestamp.from(clock.instant().plusSeconds(expired?-60:60)),owner,Timestamp.from(clock.instant()));
        return id;
    }
    private void recordSources(DeletionTaskContext context,String module,String phase) {
        if(inspectGuestSources) {
            var ids=new TransactionTemplate(managers.getIfUnique()).execute(ignored->authority.sourceGuestIds(context,module));
            sourceScopes.put(module+":"+phase,ids);
        }
    }

    private final class FakeParticipant implements AccountDeletionParticipant {
        final String module; boolean ready=true;
        Function<DeletionTaskContext,DeletionParticipantResult> prepare=context->DeletionParticipantResult.completed();
        FakeParticipant(String module) { this.module=module; }
        @Override public String module() { return module; }
        @Override public boolean ready() { return ready; }
        @Override public DeletionParticipantResult prepare(DeletionTaskContext context) {
            authority.requireValid(context,module,DeletionPhase.PREPARE); recordSources(context,module,"PREPARE");
            calls.add(module+":PREPARE"); return prepare.apply(context);
        }
        @Override public DeletionParticipantResult cleanup(DeletionTaskContext context) {
            authority.requireValid(context,module,DeletionPhase.CLEANUP); recordSources(context,module,"CLEANUP");
            calls.add(module+":CLEANUP"); return DeletionParticipantResult.completed();
        }
    }
    private static final class MutableClock extends Clock {
        private Instant value=Instant.parse("2026-10-14T11:00:00Z");
        void advance(Duration duration) { value=value.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return value; }
    }
}
