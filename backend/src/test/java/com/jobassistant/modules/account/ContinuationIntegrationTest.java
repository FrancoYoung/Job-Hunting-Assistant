package com.jobassistant.modules.account;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.account.continuation.service.*;
import com.jobassistant.modules.account.continuation.repository.JdbcContinuationRepository;
import com.jobassistant.modules.account.continuation.web.ContinuationViews.*;
import com.jobassistant.modules.account.domain.*;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.service.*;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.*;

/** Real A JDBC/locks/leases. Explicit test-only B/C participants do not represent production integrations or migrated facts. */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:continuation_integration;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.locations=classpath:db/migration/account",
    "account.deletion.worker-enabled=false","account.continuation.participant-timeout-ms=200"
})
@ActiveProfiles("account-test")
@Import(ContinuationIntegrationTest.Participants.class)
class ContinuationIntegrationTest {
    @Autowired ContinuationService service;
    @Autowired GuestIdentityService identities;
    @Autowired GuestRepository guests;
    @Autowired JdbcContinuationRepository repository;
    @Autowired AuthenticationService authentication;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestProfile profile;
    @Autowired TestTarget target;
    @Autowired ApplicationContext context;
    private Cookie cookie;
    private AccountGuest guest;

    @BeforeEach void reset() {
        SecurityContextHolder.clearContext();
        jdbc.update("DELETE FROM account_target_continuation"); jdbc.update("DELETE FROM account_flow_intent");
        jdbc.update("DELETE FROM account_transfer_job"); jdbc.update("DELETE FROM account_guest"); jdbc.update("DELETE FROM account_user");
        profile.reset(); target.reset();
        MockHttpServletResponse response=new MockHttpServletResponse();
        guest=identities.ensureGuest(new MockHttpServletRequest(),response);
        cookie=new Cookie(GuestIdentityService.COOKIE_NAME,response.getHeader("Set-Cookie").split(";",2)[0].substring(10));
        asGuest();
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    private void asGuest() { GuestPrincipal p=GuestPrincipal.from(guest); SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.authorities())); }
    private AccountPrincipal login(String name) { AccountPrincipal p=authentication.register(name,"correct horse battery staple"); asUser(p); return p; }
    private void asUser(AccountPrincipal p) { SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.authorities())); }
    private IntentView create(String targetId,String revision) { return service.create("ResumeEditorPage","GENERATE_RESUME","draft-one",revision,targetId,"target-r1"); }
    private MockHttpServletRequest request(boolean bearer) { MockHttpServletRequest r=new MockHttpServletRequest(); if(bearer)r.setCookies(cookie); return r; }
    private IntentView claim(IntentView i,boolean bearer) { return service.claim(i.intentId(),request(bearer),new MockHttpServletResponse()); }
    private TransferView complete(String id) { TransferView inspected=service.inspect(id); return service.apply(id,inspected.inspectionId(),null); }

    @Test void multipleIntentsShareOneProfileTransferWhileTargetsRemainIndependent() {
        IntentView first=create("target-one","draft/r1"),second=create("target-two","draft/r1");
        login("same_guest_owner"); IntentView claimed=claim(first,true),other=claim(second,false);
        assertThat(other.transferId()).isEqualTo(claimed.transferId());
        assertThat(guests.findById(guest.guestId()).orElseThrow().status()).isEqualTo("BOUND");
        assertThat(identities.getCurrentGuest(request(true))).isEmpty();
        assertThat(complete(claimed.transferId()).transferState()).isEqualTo("COMPLETED");
        assertThat(service.continueTarget(first.intentId(),1,request(false)).intentState()).isEqualTo("READY");
        assertThat(service.continueTarget(second.intentId(),1,request(false)).intentState()).isEqualTo("READY");
        assertThat(profile.committed.get()).isEqualTo(1); assertThat(target.operations.size()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isEqualTo(1);
    }
    @Test void anotherAccountCannotReadOrClaimBoundIntentsEvenWithTheOldCookie() {
        IntentView intent=create("target-one","r1"); login("original_owner"); claim(intent,true);
        login("another_owner");
        assertThatThrownBy(() -> claim(intent,true)).isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("RESOURCE_NOT_FOUND"));
        assertThatThrownBy(() -> service.read(intent.intentId(),request(true))).isInstanceOf(ContinuationHttpException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isEqualTo(1);
    }
    @Test void firstClaimRequiresTheValidGuestCookieAndExpiryIsCheckedBeforeBinding() {
        IntentView intent=create("target-one","r1"); login("no_proof_owner");
        assertThatThrownBy(() -> claim(intent,false)).isInstanceOf(ContinuationHttpException.class);
        jdbc.update("UPDATE account_flow_intent SET expires_at=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(1)),intent.intentId());
        assertThatThrownBy(() -> claim(intent,true)).isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("FLOW_INTENT_EXPIRED"));
        assertThat(guests.findById(guest.guestId()).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isZero();
    }
    @Test void differingDraftRevisionsCannotBorrowAnotherIntentsSuccessfulTransfer() {
        IntentView first=create("target-one","draft-r1"),second=create("target-two","draft-r2");
        login("changed_draft_owner"); IntentView claimed=claim(first,true); complete(claimed.transferId());
        assertThatThrownBy(() -> claim(second,false)).isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("REVISION_CONFLICT"));
        assertThat(repository.intent(second.intentId(),false).orElseThrow().transferId()).isNull();
        assertThat(profile.committed.get()).isEqualTo(1);
    }
    @Test void conflictsExposeSafeInspectionMetadataAndRequireTheProviderApprovalToken() {
        IntentView intent=create("target-one","draft-r1"); login("conflict_owner"); String id=claim(intent,true).transferId();
        profile.inspectionState=InspectionState.CONFLICT;
        ContinuationHttpException conflict=catchThrowableOfType(() -> service.inspect(id),ContinuationHttpException.class);
        assertThat(conflict.code()).isEqualTo("TRANSFER_CONFLICT");
        TransferView view=(TransferView)conflict.data(); assertThat(view.inspectionId()).isNotBlank();
        assertThat(view.conflictSummary().affectedSections()).containsExactly("projects");
        assertThatThrownBy(() -> service.apply(id,view.inspectionId(),null)).isInstanceOf(ContinuationHttpException.class);
        assertThat(profile.calls.get()).isZero();
        assertThat(service.apply(id,view.inspectionId(),"approved-opaque-token").transferState()).isEqualTo("COMPLETED");
        assertThat(service.transfer(id).toString()).doesNotContain("approved-opaque-token","leaseToken");
        assertThat(jdbc.queryForObject("SELECT resolution_token FROM account_transfer_job WHERE id=?",String.class,id)).isNull();
    }
    @Test void staleInspectionNeverStartsAnApply() {
        IntentView intent=create("target-one","r1"); login("stale_owner"); String id=claim(intent,true).transferId();
        profile.inspectionState=InspectionState.STALE;
        assertThatThrownBy(() -> service.inspect(id)).isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("REVISION_CONFLICT"));
        TransferView view=service.transfer(id);
        assertThatThrownBy(() -> service.apply(id,view.inspectionId(),"approved-opaque-token")).isInstanceOf(ContinuationHttpException.class);
        assertThat(profile.calls.get()).isZero();
    }
    @Test void failedApplyRetriesTheSameTransferIdAndDoesNotDuplicateCommittedResults() {
        IntentView intent=create("target-one","r1"); login("retry_owner"); String id=claim(intent,true).transferId();
        TransferView ready=service.inspect(id); profile.failApply=true;
        assertThatThrownBy(() -> service.apply(id,ready.inspectionId(),null)).isInstanceOf(ContinuationHttpException.class)
            .hasMessageNotContaining("private participant details");
        assertThat(service.transfer(id).transferState()).isEqualTo("RETRY_REQUIRED"); profile.failApply=false;
        assertThat(service.retry(id).transferState()).isEqualTo("COMPLETED");
        service.retry(id); assertThat(profile.calls.get()).isEqualTo(2); assertThat(profile.committed.get()).isEqualTo(1);
        assertThat(profile.ids).containsExactly(id,id);
    }
    @Test void targetFailureDoesNotRollBackTheSuccessfulSharedProfileTransfer() {
        IntentView intent=create("target-one","r1"); login("target_retry_owner"); String id=claim(intent,true).transferId(); complete(id);
        target.fail=true;
        assertThatThrownBy(() -> service.continueTarget(intent.intentId(),1,request(false))).isInstanceOf(ContinuationHttpException.class);
        assertThat(service.transfer(id).transferState()).isEqualTo("COMPLETED");
        assertThat(service.read(intent.intentId(),request(false)).targetState()).isEqualTo("RETRY_REQUIRED");
        target.fail=false; assertThat(service.continueTarget(intent.intentId(),1,request(false)).intentState()).isEqualTo("READY");
        assertThat(profile.calls.get()).isEqualTo(1);
    }
    @Test void changedTargetVersionFencesAResultThatArrivesFromTheOldChoice() {
        IntentView intent=create("target-one","r1"); login("version_owner"); complete(claim(intent,true).transferId());
        target.hook=() -> service.updateTarget(intent.intentId(),"target-two","opaque/new-r2",1,request(false));
        assertThatThrownBy(() -> service.continueTarget(intent.intentId(),1,request(false))).isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("REVISION_CONFLICT"));
        IntentView changed=service.read(intent.intentId(),request(false)); assertThat(changed.contextVersion()).isEqualTo(2);
        assertThat(changed.targetId()).isEqualTo("target-two"); assertThat(changed.targetState()).isEqualTo("PENDING"); assertThat(changed.readyRoute()).isNull();
        target.hook=null;
        IntentView ready=service.continueTarget(intent.intentId(),2,request(false));
        assertThat(ready.readyRoute().name()).isEqualTo("ResumeEditorPage");
        assertThat(ready.readyRoute().query()).containsExactlyEntriesOf(Map.of("intentId",intent.intentId()));
    }
    @Test void unclaimedGuestTargetUpdateIsRejectedBeforeCallingTheParticipant() {
        IntentView intent=create("target-one","r1"); login("unclaimed_target_owner");
        int validations=target.validationCalls.get();
        assertThatThrownBy(() -> service.updateTarget(intent.intentId(),"target-two","r2",1,request(true)))
            .isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("INTENT_NOT_CLAIMED"));
        assertThat(target.validationCalls.get()).isEqualTo(validations);
        var unchanged=repository.intent(intent.intentId(),false).orElseThrow();
        assertThat(unchanged.userId()).isNull(); assertThat(unchanged.targetId()).isEqualTo("target-one");
        assertThat(unchanged.contextVersion()).isEqualTo(1); assertThat(repository.target(intent.intentId(),2)).isEmpty();
        assertThat(guests.findById(guest.guestId()).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isZero();

        claim(intent,true);
        IntentView updated=service.updateTarget(intent.intentId(),"target-two","opaque/r2",1,request(false));
        assertThat(updated.targetId()).isEqualTo("target-two"); assertThat(updated.contextVersion()).isEqualTo(2);
        assertThat(updated.transferId()).isNotNull(); assertThat(profile.calls.get()).isZero();
    }
    @Test void userOwnedIntentCanUpdateItsTargetWithoutAGuestClaim() {
        AccountPrincipal owner=login("user_target_owner"); IntentView intent=create("target-one","r1");
        assertThat(service.continueTarget(intent.intentId(),1,request(false)).targetState()).isEqualTo("READY");
        IntentView updated=service.updateTarget(intent.intentId(),"target-two","opaque/r2",1,request(false));
        assertThat(updated.targetId()).isEqualTo("target-two"); assertThat(updated.targetRevision()).isEqualTo("opaque/r2");
        assertThat(updated.contextVersion()).isEqualTo(2); assertThat(updated.targetState()).isEqualTo("PENDING");
        assertThat(updated.transferId()).isNull(); assertThat(updated.readyRoute()).isNull();
        assertThat(repository.intent(intent.intentId(),false).orElseThrow().userId()).isEqualTo(owner.userId());
        assertThat(repository.target(intent.intentId(),1).orElseThrow().state()).isEqualTo("CANCELLED");
    }
    @Test void targetUpdateRechecksPersistedOwnerAfterParticipantValidation() {
        AccountPrincipal original=login("original_target_owner"); IntentView intent=create("target-one","r1");
        AccountPrincipal next=login("next_target_owner"); asUser(original);
        // Model an ownership change between the initial authorization and acquisition of the intent row lock.
        target.validationHook=() -> jdbc.update("UPDATE account_flow_intent SET user_id=? WHERE id=?",next.userId(),intent.intentId());
        assertThatThrownBy(() -> service.updateTarget(intent.intentId(),"target-two","r2",1,request(false)))
            .isInstanceOf(ContinuationHttpException.class)
            .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("RESOURCE_NOT_FOUND"));
        var unchanged=repository.intent(intent.intentId(),false).orElseThrow();
        assertThat(unchanged.userId()).isEqualTo(next.userId()); assertThat(unchanged.targetId()).isEqualTo("target-one");
        assertThat(unchanged.contextVersion()).isEqualTo(1); assertThat(repository.target(intent.intentId(),2)).isEmpty();
        assertThat(repository.target(intent.intentId(),1).orElseThrow().state()).isEqualTo("PENDING");
    }
    @Test void userIntentCanOnlyBeRestoredByTheSameUserAndNeedsNoGuestTransfer() {
        AccountPrincipal owner=login("user_intent_owner"); IntentView intent=create("target-one","opaque revision/1");
        assertThat(intent.transferId()).isNull(); assertThat(service.continueTarget(intent.intentId(),1,request(false)).intentState()).isEqualTo("READY");
        login("other_user_intent_owner"); assertThatThrownBy(() -> service.read(intent.intentId(),request(false))).isInstanceOf(ContinuationHttpException.class);
        asUser(owner); assertThat(service.read(intent.intentId(),request(false)).intentState()).isEqualTo("READY"); assertThat(profile.calls.get()).isZero();
    }
    @Test void deletionDuringAParticipantCallPreventsAFromPublishingItsResult() {
        IntentView intent=create("target-one","r1"); AccountPrincipal owner=login("deleting_owner"); String id=claim(intent,true).transferId(); TransferView ready=service.inspect(id);
        profile.hook=() -> jdbc.update("UPDATE account_user SET status='DELETING',auth_version=auth_version+1 WHERE id=?",owner.userId());
        assertThatThrownBy(() -> service.apply(id,ready.inspectionId(),null)).isInstanceOf(AccountException.class)
            .satisfies(e -> assertThat(((AccountException)e).code()).isEqualTo("ACCOUNT_DELETING"));
        assertThat(repository.transfer(id,false).orElseThrow().state()).isNotEqualTo("COMPLETED");
        assertThat(repository.transfer(id,false).orElseThrow().profileId()).isNull();
    }
    @Test void malformedParticipantResultCannotBecomeCompleted() {
        IntentView intent=create("target-one","r1"); login("invalid_result_owner"); String id=claim(intent,true).transferId(); TransferView ready=service.inspect(id);
        profile.nullResult=true;
        assertThatThrownBy(() -> service.apply(id,ready.inspectionId(),null)).isInstanceOf(ContinuationHttpException.class);
        assertThat(service.transfer(id).transferState()).isEqualTo("RETRY_REQUIRED");
        assertThat(service.transfer(id).profileId()).isNull();
    }
    @Test void participantTimeoutLeavesRetryableStateAndIgnoresTheLateResult() throws Exception {
        IntentView intent=create("target-one","r1"); login("timeout_owner"); String id=claim(intent,true).transferId(); TransferView ready=service.inspect(id);
        CountDownLatch release=new CountDownLatch(1),finished=new CountDownLatch(1);
        profile.hook=() -> { boolean done=false; while(!done)try { release.await(); done=true; }catch(InterruptedException ignored) { } };
        profile.finished=finished;
        try {
            assertThatThrownBy(() -> service.apply(id,ready.inspectionId(),null)).isInstanceOf(ContinuationHttpException.class)
                .satisfies(e -> assertThat(((ContinuationHttpException)e).code()).isEqualTo("PARTICIPANT_TIMEOUT"));
            assertThat(service.transfer(id).transferState()).isEqualTo("RETRY_REQUIRED");
        } finally { release.countDown(); }
        assertThat(finished.await(3,TimeUnit.SECONDS)).isTrue();
        assertThat(service.transfer(id).transferState()).isEqualTo("RETRY_REQUIRED"); assertThat(service.transfer(id).profileId()).isNull();
    }
    @Test void twoAccountsCompetingForOneGuestCannotBothBindIt() throws Exception {
        IntentView intent=create("target-one","r1"); AccountPrincipal one=login("race_owner_one"),two=login("race_owner_two");
        CountDownLatch start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var jobs=List.of(one,two).stream().map(p -> executor.submit(() -> {
                asUser(p); start.await();
                try { claim(intent,true); return true; }catch(ContinuationHttpException denied) { return false; }
                finally { SecurityContextHolder.clearContext(); }
            })).toList();
            start.countDown(); assertThat(List.of(jobs.get(0).get(5,TimeUnit.SECONDS),jobs.get(1).get(5,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(true,false);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isEqualTo(1);
        assertThat(guests.findById(guest.guestId()).orElseThrow().boundUserId()).isIn(one.userId(),two.userId());
    }

    @Test void expiredTargetLeaseCanBeResumedAfterRefreshWithTheSameParticipantOperationId() {
        IntentView intent=create("target-one","r1"); login("crashed_target_owner"); complete(claim(intent,true).transferId());
        String operationId=intent.intentId()+":1";
        target.operations.put(operationId,new TargetContinuationResult(TargetResultState.READY,new TargetReference("owned-target-one","target-r1","岗位示例"),null));
        jdbc.update("""
            UPDATE account_target_continuation SET state='RUNNING',lease_token=?,lease_until=?,attempts=1
            WHERE intent_id=? AND context_version=1
            """,java.util.UUID.randomUUID().toString(),Timestamp.from(Instant.now().minusSeconds(1)),intent.intentId());
        ContinuationService fresh=new ContinuationService(context.getBean(AccountApi.class),context.getBean(AccountWriteGuard.class),guests,identities,
            context.getBeanProvider(JdbcContinuationRepository.class),context.getBeanProvider(org.springframework.transaction.PlatformTransactionManager.class),
            context.getBeanProvider(ProfileContinuationParticipant.class),context.getBeanProvider(TargetContinuationParticipant.class),
            context.getBean(java.time.Clock.class),context.getBean(ContinuationParticipantInvoker.class));
        IntentView refreshed=fresh.read(intent.intentId(),request(false));
        assertThat(refreshed.targetState()).isEqualTo("RETRY_REQUIRED"); assertThat(refreshed.readyRoute()).isNull();
        assertThat(fresh.continueTarget(intent.intentId(),1,request(false)).intentState()).isEqualTo("READY");
        assertThat(target.operations.keySet()).containsExactly(operationId);
        assertThat(repository.target(intent.intentId(),1).orElseThrow().attempts()).isEqualTo(2);
    }

    @Test void participantThreadsSeeTheTrustedCallerWithoutSharingContextOrLeakingItToAnonymousCalls() {
        AccountPrincipal owner=login("thread_context_owner");
        AccountApi accounts=context.getBean(AccountApi.class);
        var original=SecurityContextHolder.getContext(); CurrentActor expected=accounts.currentActor();
        ContinuationParticipantInvoker isolated=new ContinuationParticipantInvoker(1000);
        try {
            // Exercise every core worker, including a participant that mutates its own context container.
            for(int call=0;call<4;call++) {
                CurrentActor observed=isolated.invoke(() -> {
                    assertThat(SecurityContextHolder.getContext()).isNotSameAs(original);
                    CurrentActor actor=accounts.currentActor();
                    assertThat(accounts.currentUser().userId()).isEqualTo(owner.userId());
                    SecurityContextHolder.getContext().setAuthentication(null);
                    return actor;
                });
                assertThat(observed).isEqualTo(expected);
                assertThat(SecurityContextHolder.getContext()).isSameAs(original);
                assertThat(accounts.currentActor()).isEqualTo(expected);
            }
            SecurityContextHolder.clearContext();
            for(int call=0;call<8;call++) {
                isolated.invoke(() -> {
                    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
                    assertThatThrownBy(accounts::currentActor).isInstanceOf(AccountException.class)
                        .satisfies(e -> assertThat(((AccountException)e).code()).isEqualTo("UNAUTHENTICATED"));
                    return null;
                });
            }
        } finally { isolated.close(); }
    }

    @TestConfiguration static class Participants {
        @Bean TestProfile profileParticipant() { return new TestProfile(); }
        @Bean TestTarget targetParticipant() { return new TestTarget(); }
    }
    static class TestProfile implements ProfileContinuationParticipant {
        volatile InspectionState inspectionState; volatile boolean failApply,nullResult; volatile Runnable hook; volatile CountDownLatch finished;
        final AtomicInteger calls=new AtomicInteger(),committed=new AtomicInteger(); final List<String> ids=new CopyOnWriteArrayList<>();
        final Map<String,ProfileApplyResult> results=new ConcurrentHashMap<>();
        void reset(){inspectionState=InspectionState.READY;failApply=false;nullResult=false;hook=null;finished=null;calls.set(0);committed.set(0);ids.clear();results.clear();}
        private void outsideTransaction(){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();}
        public DraftReference validateDraft(CurrentActor actor,DraftReference draft){outsideTransaction();return draft;}
        public ProfileInspection inspect(ProfileTransferContext context){outsideTransaction();return new ProfileInspection(java.util.UUID.randomUUID().toString(),inspectionState,
            inspectionState==InspectionState.STALE?"changed-revision":context.source().revision(),"user-profile-r1",Instant.now().plusSeconds(300),
            inspectionState==InspectionState.CONFLICT?new ConflictSummary(List.of("projects"),2):null);}
        public ProfileApplyResult apply(ProfileApplyContext context){outsideTransaction();calls.incrementAndGet();ids.add(context.transfer().transferId());
            try { if(hook!=null)hook.run();if(failApply)throw new IllegalStateException("private participant details");if(nullResult)return null;
                if(inspectionState==InspectionState.CONFLICT&&!"approved-opaque-token".equals(context.resolutionToken()))throw new IllegalArgumentException("approval rejected");
                return results.computeIfAbsent(context.transfer().transferId(),id -> {committed.incrementAndGet();return new ProfileApplyResult(ProfileApplyState.COMPLETED,new ProfileReference("profile-confirmed","profile/opaque-r1"),null);});
            } finally {if(finished!=null)finished.countDown();}}
    }
    static class TestTarget implements TargetContinuationParticipant {
        volatile boolean fail; volatile Runnable hook,validationHook;
        final AtomicInteger validationCalls=new AtomicInteger();
        final Map<String,TargetContinuationResult> operations=new ConcurrentHashMap<>();
        void reset(){fail=false;hook=null;validationHook=null;validationCalls.set(0);operations.clear();}
        public TargetReference validateTarget(CurrentActor actor,TargetReference target){
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();validationCalls.incrementAndGet();
            if(validationHook!=null)validationHook.run();
            return new TargetReference(target.targetId(),target.revision(),"岗位示例");}
        public TargetContinuationResult continueTarget(TargetContinuationContext context){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if(hook!=null)hook.run();if(fail)throw new IllegalStateException("private target details");
            return operations.computeIfAbsent(context.operationId(),id -> new TargetContinuationResult(TargetResultState.READY,
                new TargetReference("owned-"+context.target().targetId(),context.target().revision(),"岗位示例"),null));}
    }
}
