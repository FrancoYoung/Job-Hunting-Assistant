package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.api.ProfileContinuationModels.*;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;
import tools.jackson.databind.json.JsonMapper;
import javax.sql.DataSource;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real B JDBC transactions with public A port fixtures; no A tables or fake production provider. */
class ProfileContinuationTest {
    static class MutableClock extends Clock {
        Instant current=Instant.parse("2026-10-28T10:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return current; }
    }
    static class Identity { final AtomicReference<CurrentActor> actor=new AtomicReference<>(); }
    @TestConfiguration @EnableTransactionManagement(proxyTargetClass=true)
    static class Config {
        @Bean MutableClock clock() { return new MutableClock(); }
        @Bean Identity identity() { return new Identity(); }
        @Bean DataSource source() { return new DriverManagerDataSource("jdbc:h2:mem:continuation_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa",""); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean JsonMapper json() { return JsonMapper.builder().findAndAddModules().build(); }
        @Bean JdbcProfileRepository profiles(JdbcTemplate jdbc,JsonMapper json) { return new JdbcProfileRepository(jdbc,json); }
        @Bean JdbcProfileContinuationRepository continuations(JdbcTemplate jdbc,JsonMapper json) { return new JdbcProfileContinuationRepository(jdbc,json); }
        @Bean AccountApi accounts(Identity identity) {
            var accounts=mock(AccountApi.class);
            when(accounts.currentActor()).thenAnswer(call->identity.actor.get());
            when(accounts.currentUser()).thenAnswer(call->identity.actor.get()==null?null:identity.actor.get().user());
            return accounts;
        }
        @Bean AccountWriteGuard guard() {
            var guard=mock(AccountWriteGuard.class);
            doAnswer(call->{ assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); return null; }).when(guard).requireActiveUserForWrite(anyString());
            doAnswer(call->{ assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); return null; }).when(guard).requireActiveGuestForWrite(anyString());
            return guard;
        }
        @Bean(destroyMethod="close") jakarta.validation.ValidatorFactory validation() { return Validation.buildDefaultValidatorFactory(); }
        @Bean ProfileService validationService(AccountApi accounts,JdbcProfileRepository profiles,jakarta.validation.ValidatorFactory validation,AccountWriteGuard guard) {
            return new ProfileService(accounts,profiles,validation.getValidator(),guard);
        }
        @Bean ProfileOriginalTransfer originalTransfer() { return mock(ProfileOriginalTransfer.class); }
        @Bean ProfileContinuationService service(AccountApi accounts,AccountWriteGuard guard,JdbcProfileRepository profiles,ProfileService validation,
            ObjectProvider<JdbcProfileContinuationRepository> repository,ObjectProvider<ProfileOriginalTransfer> originals,MutableClock clock) {
            return new ProfileContinuationService(accounts,guard,profiles,validation,repository,originals,clock);
        }
    }
    private AnnotationConfigApplicationContext context;
    private ProfileContinuationService service;
    private JdbcProfileRepository profiles;
    private JdbcTemplate jdbc;
    private MutableClock clock;
    private Identity identity;
    @BeforeEach void setup() throws Exception {
        context=new AnnotationConfigApplicationContext(Config.class); jdbc=context.getBean(JdbcTemplate.class);
        for(String name:List.of("V202610102000002__profile_documents.sql","V202610281600002__profile_continuation.sql")) {
            var script=Files.readString(Path.of("src/main/resources/db/migration/profile",name));
            script=script.replaceAll(" CHARACTER SET [a-z0-9_]+ COLLATE [a-z0-9_]+","");
            script=String.join("\n",script.lines().filter(line->!line.strip().startsWith("INDEX ")).toList()).replaceAll(",\\s*\\)",")");
            for(String sql:script.split(";")) if(!sql.isBlank()) jdbc.execute(sql);
        }
        jdbc.execute("CREATE TABLE profile_target_epoch (owner_id VARCHAR(100) PRIMARY KEY,generation BIGINT NOT NULL)");
        jdbc.execute("ALTER TABLE profile_continuation_inspection ADD target_generation BIGINT NOT NULL DEFAULT 0");
        service=context.getBean(ProfileContinuationService.class); profiles=context.getBean(JdbcProfileRepository.class);
        clock=context.getBean(MutableClock.class); identity=context.getBean(Identity.class); guest("guest-a");
    }
    @AfterEach void close() { if(context!=null) context.close(); }
    private CurrentActor guest(String id) { var actor=CurrentActor.forGuest(new CurrentGuest(id,clock.instant().plusSeconds(3600))); identity.actor.set(actor); return actor; }
    private void user(String id) { identity.actor.set(CurrentActor.forUser(new CurrentUser(id,"fictional","STUDENT"))); }
    private ProfileDocument savedGuest() { return service.saveDraft(new SaveDraft(0,ProfileServiceTest.complete())); }
    private String receipt(ProfileDocument draft) { return service.issueReceipt(new ReceiptRequest(draft.profileId(),Long.toString(draft.revision()))).receipt(); }
    private Review claimed() { var saved=savedGuest(); String receipt=receipt(saved); user("user-a"); return service.claimReceipt(receipt); }

    @Test void guestRevisionsAreServerOwnedAndCannotCrossNamespacesOrStaleSave() {
        var saved=savedGuest(); assertThat(saved.profileId()).isNotEqualTo("client-id"); assertThat(saved.revision()).isEqualTo(1);
        assertThat(service.readDraft()).isEqualTo(saved);
        assertThatThrownBy(()->service.saveDraft(new SaveDraft(0,ProfileServiceTest.complete()))).isInstanceOf(ProfileException.class);
        var actorA=identity.actor.get(); guest("guest-b");
        assertThat(service.readDraft().revision()).isZero();
        assertThatThrownBy(()->service.validateDraft(identity.actor.get(),new DraftReference(saved.profileId(),"1"))).isInstanceOf(ProfileException.class);
        user("user-a");
        assertThat(service.validateDraft(actorA,new DraftReference(saved.profileId(),"1"))).isEqualTo(new DraftReference(saved.profileId(),"1"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_guest_draft_history",Integer.class)).isEqualTo(1);
    }
    @Test void receiptClaimIsBoundToOneUserAndClosesAllGuestAccess() {
        var saved=savedGuest(); String credential=receipt(saved); user("user-a"); var review=service.claimReceipt(credential);
        assertThat(review.origin()).isEqualTo("PROFILE"); assertThat(service.claimReceipt(credential).transferId()).isEqualTo(review.transferId());
        user("user-b"); assertThatThrownBy(()->service.claimReceipt(credential)).isInstanceOf(ProfileException.class);
        assertThatThrownBy(()->service.review(review.transferId())).isInstanceOf(ProfileException.class);
        guest("guest-a"); assertThatThrownBy(()->service.readDraft()).isInstanceOf(ProfileException.class);
        assertThatThrownBy(()->service.saveDraft(new SaveDraft(1,saved))).isInstanceOf(ProfileException.class);
        assertThatThrownBy(()->service.requireReadableGuest("guest-a")).isInstanceOf(ProfileException.class);
    }
    @Test void expiredOrChangedReceiptDoesNotBindOrModifyTheTarget() {
        var saved=savedGuest(); String credential=receipt(saved);
        service.saveDraft(new SaveDraft(1,saved)); user("user-a");
        assertThatThrownBy(()->service.claimReceipt(credential)).isInstanceOf(ProfileException.class);
        assertThat(profiles.find("user-a")).isEmpty();
        guest("guest-b"); var next=savedGuest(); String expired=receipt(next); clock.current=clock.current.plusSeconds(601); user("user-a");
        assertThatThrownBy(()->service.claimReceipt(expired)).isInstanceOf(ProfileException.class).hasMessageContaining("过期");
    }
    @Test void aClaimedReceiptCanRecoverAfterExpiryOnlyForTheSameAuthenticatedUser() {
        var draft=savedGuest(); String credential=receipt(draft); user("user-a"); var claimed=service.claimReceipt(credential);
        clock.current=clock.current.plusSeconds(601);
        assertThat(service.claimReceipt(credential).transferId()).isEqualTo(claimed.transferId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_continuation_transfer",Integer.class)).isEqualTo(1);
        user("user-b"); assertThatThrownBy(()->service.claimReceipt(credential)).isInstanceOf(ProfileException.class);
    }
    @Test void readyNullApplyCommitsFactsHistoryOriginalTransferAndDurableIdempotence() {
        var review=claimed(); var result=service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null));
        assertThat(result.completed()).isTrue(); assertThat(result.result().revision()).isEqualTo(1);
        assertThat(result.result().experiences()).allMatch(ProfileDocument.Experience::confirmed);
        clock.current=clock.current.plusSeconds(700);
        var repeated=service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null));
        assertThat(repeated.result()).isEqualTo(result.result());
        assertThat(profiles.findRevision("user-a",1)).contains(result.result());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_document_history",Integer.class)).isEqualTo(1);
        verify(context.getBean(ProfileOriginalTransfer.class),times(1)).moveGuestOriginals("guest-a","user-a");
    }
    @Test void originalPublicationFailureRollsBackTargetHistoryAndCompletion() {
        var review=claimed(); doThrow(new IllegalStateException("fixture original failure")).when(context.getBean(ProfileOriginalTransfer.class)).moveGuestOriginals("guest-a","user-a");
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null))).isInstanceOf(IllegalStateException.class);
        assertThat(profiles.find("user-a")).isEmpty(); assertThat(service.review(review.transferId()).completed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_document_history",Integer.class)).isZero();
    }
    @Test void readyExplicitChoiceRequiresItsExactTokenAndStillKeepsAReadyNullDefault() {
        var review=claimed();
        var choice=service.resolve(review.transferId(),new ResolutionRequest(review.inspectionId(),ProfileTransferApi.Strategy.REPLACE));
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null))).isInstanceOf(ProfileException.class);
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),"x".repeat(43)))).isInstanceOf(ProfileException.class);
        assertThat(profiles.find("user-a")).isEmpty();
        assertThat(service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),choice.resolutionToken())).completed()).isTrue();
    }
    @Test void aConflictNeedsAnExplicitTokenAndKeepsAccountBasicsOnMerge() {
        user("user-a"); var account=context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        guest("guest-a"); var review=claimed();
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null))).isInstanceOf(ProfileException.class);
        var token=service.resolve(review.transferId(),new ResolutionRequest(review.inspectionId(),ProfileTransferApi.Strategy.MERGE));
        var result=service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),token.resolutionToken()));
        assertThat(result.result().basics()).isEqualTo(account.basics()); assertThat(result.result().revision()).isEqualTo(2);
        assertThat(result.result().experiences()).hasSize(2); assertThat(profiles.findRevision("user-a",1)).contains(account);
    }
    @Test void resolutionTokensCannotSurviveAbaTargetReplacementOrReinspection() {
        user("user-a"); context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        guest("guest-a"); var review=claimed();
        var token=service.resolve(review.transferId(),new ResolutionRequest(review.inspectionId(),ProfileTransferApi.Strategy.REPLACE));
        context.getBean(ProfileService.class).deleteOwnProfile(); context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),token.resolutionToken()))).isInstanceOf(ProfileException.class);
        var refreshed=service.reinspect(review.transferId());
        assertThat(refreshed.inspectionId()).isNotEqualTo(review.inspectionId());
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(refreshed.inspectionId(),token.resolutionToken()))).isInstanceOf(ProfileException.class);
    }
    @Test void anEmptyTargetCreatedAndClearedAgainCannotReuseTheOldReadyInspection() {
        var review=claimed();
        context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        context.getBean(ProfileService.class).deleteOwnProfile();
        assertThat(profiles.find("user-a")).isEmpty();
        assertThatThrownBy(()->service.applyIndependent(review.transferId(),new ApplyRequest(review.inspectionId(),null))).isInstanceOf(ProfileException.class);
        assertThat(service.review(review.transferId()).completed()).isFalse();
    }
    @Test void aStaleAReferenceCannotPermanentlyBindTheNewerGuestSource() {
        var original=savedGuest(); service.saveDraft(new SaveDraft(1,original)); user("user-a");
        var transfer=new ProfileTransferContext(UUID.randomUUID().toString(),"guest-a","user-a",new DraftReference(original.profileId(),"1"));
        assertThatThrownBy(()->service.inspect(transfer)).isInstanceOf(ProfileException.class).hasMessageContaining("重新保存并发起");
        assertThat(jdbc.queryForObject("SELECT bound_user_id FROM profile_guest_draft WHERE guest_id='guest-a'",String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_continuation_transfer",Integer.class)).isZero();
    }
    @Test void aPortPreservesOriginAndChecksUserAndPermanentTransferTuple() {
        var saved=savedGuest(); user("user-a");
        var transfer=new ProfileTransferContext(UUID.randomUUID().toString(),"guest-a","user-a",new DraftReference(saved.profileId(),"1"));
        var inspected=service.inspect(transfer); assertThat(inspected.state()).isEqualTo(InspectionState.READY);
        assertThatThrownBy(()->service.reinspect(transfer.transferId())).isInstanceOf(ProfileException.class).hasMessageContaining("账号接续");
        var completed=service.apply(new ProfileApplyContext(transfer,inspected.inspectionId(),inspected.sourceRevision(),inspected.targetRevision(),null));
        assertThat(completed.state()).isEqualTo(ProfileApplyState.COMPLETED); assertThat(service.review(transfer.transferId()).origin()).isEqualTo("ACCOUNT");
        user("user-b"); assertThatThrownBy(()->service.inspect(transfer)).isInstanceOf(ProfileException.class);
        user("user-a"); var reused=new ProfileTransferContext(transfer.transferId(),"another-guest","user-a",transfer.source());
        assertThatThrownBy(()->service.apply(new ProfileApplyContext(reused,inspected.inspectionId(),"1",inspected.targetRevision(),null))).isInstanceOf(ProfileException.class);
    }
    @Test void conflictSummaryContainsOnlyActualMetadataDifferences() {
        user("user-a"); var account=context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        guest("guest-a");
        var original=ProfileServiceTest.complete();
        var guestDocument=new ProfileDocument(original.profileId(),0,new ProfileDocument.Basics("另一虚构同学","","student@example.invalid","",true),original.experiences(),original.preferences(),List.of());
        var saved=service.saveDraft(new SaveDraft(0,guestDocument)); user("user-a");
        var inspected=service.inspect(new ProfileTransferContext(UUID.randomUUID().toString(),"guest-a","user-a",new DraftReference(saved.profileId(),"1")));
        assertThat(inspected.conflictSummary().affectedSections()).containsExactly("basics");
        assertThat(inspected.conflictSummary().itemCount()).isEqualTo(1);
        assertThat(inspected.toString()).doesNotContain(account.basics().name()).doesNotContain("另一虚构同学");
    }
    @Test void explicitReplacePreservesSourceConfirmationAndOriginalAccountHistory() {
        user("user-a"); var originalAccount=context.getBean(ProfileService.class).save(ProfileServiceTest.complete(),0);
        guest("guest-a"); var source=ProfileServiceTest.complete();
        var unconfirmed=ProfileServiceTest.entry("candidate",ProfileDocument.Module.PROJECT,"待核对课程项目",false);
        var guestDocument=new ProfileDocument(source.profileId(),0,new ProfileDocument.Basics("待核对虚构姓名","","student@example.invalid","",false),List.of(unconfirmed),ProfileDocument.empty().preferences(),List.of());
        var draft=service.saveDraft(new SaveDraft(0,guestDocument)); var credential=receipt(draft); user("user-a"); var view=service.claimReceipt(credential);
        var choice=service.resolve(view.transferId(),new ResolutionRequest(view.inspectionId(),ProfileTransferApi.Strategy.REPLACE));
        var completed=service.applyIndependent(view.transferId(),new ApplyRequest(view.inspectionId(),choice.resolutionToken()));
        assertThat(completed.result().profileId()).isEqualTo(originalAccount.profileId());
        assertThat(completed.result().experiences()).hasSize(1).allMatch(entry->!entry.confirmed());
        assertThat(context.getBean(ProfileService.class).getConfirmedSnapshot("user-a").facts()).isEmpty();
        assertThat(profiles.findRevision("user-a",1)).contains(originalAccount);
    }
    @Test void deletionClosureProtectsAnotherUsersBoundGuestAndLeavesBlockingTombstones() {
        var a=claimed(); guest("guest-b"); var b=claimedBy("user-b");
        var transaction=new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
        transaction.executeWithoutResult(status->{
            assertThat(service.guestIdsForUser("user-a",List.of("guest-b","guest-c"))).containsExactlyInAnyOrder("guest-a","guest-c");
            service.fenceGuestDraftsForDeletion("user-a",List.of("guest-b","guest-c"));
            service.deleteContinuationDataForAccount("user-a",List.of("guest-b","guest-c"));
        });
        user("user-a"); assertThatThrownBy(()->service.review(a.transferId())).isInstanceOf(ProfileException.class);
        user("user-b"); assertThat(service.review(b.transferId()).guest().revision()).isEqualTo(1);
        guest("guest-c"); assertThatThrownBy(()->service.saveDraft(new SaveDraft(0,ProfileServiceTest.complete()))).isInstanceOf(ProfileException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_login_receipt WHERE guest_id='guest-a'",Integer.class)).isZero();
    }
    private Review claimedBy(String user) { var saved=savedGuest(); String receipt=receipt(saved); user(user); return service.claimReceipt(receipt); }
}
