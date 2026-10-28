package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.api.ProfileContinuationModels.*;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.service.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;
import javax.sql.DataSource;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Explicit opt-in: mvnw -Dtest=ProfileMysqlIT test. Never uses the application's database. */
class ProfileMysqlIT {
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static JdbcProfileRepository profiles;
    private static JdbcPdfOriginalRepository originals;

    static class Identity { final ThreadLocal<CurrentActor> actor = new ThreadLocal<>(); }
    /** Public A-port fixture with a real InnoDB row lock; no production A tables are accessed. */
    static class UserWriteGuard implements AccountWriteGuard {
        final JdbcTemplate jdbc;
        final ThreadLocal<CountDownLatch> beforeLock = new ThreadLocal<>();
        UserWriteGuard(JdbcTemplate jdbc) { this.jdbc = jdbc; }
        public void requireActiveUserForWrite(String userId) {
            var signal = beforeLock.get();
            if (signal != null) { beforeLock.remove(); signal.countDown(); }
            jdbc.queryForObject("SELECT owner_id FROM profile_fixture_user_write_guard WHERE owner_id=? FOR UPDATE", String.class, userId);
        }
        public void requireActiveGuestForWrite(String guestId) { }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Transactions {
        @Bean PlatformTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean JdbcProfileRepository profiles(JdbcTemplate jdbc) { return new JdbcProfileRepository(jdbc, JsonMapper.builder().findAndAddModules().build()); }
        @Bean JdbcPdfOriginalRepository originals(JdbcTemplate jdbc) { return new JdbcPdfOriginalRepository(jdbc); }
        @Bean Identity identity() { return new Identity(); }
        @Bean UserWriteGuard guard(JdbcTemplate jdbc) { return new UserWriteGuard(jdbc); }
        @Bean AccountApi accounts(Identity identity) {
            var account = mock(AccountApi.class);
            when(account.currentActor()).thenAnswer(call -> identity.actor.get());
            when(account.currentUser()).thenAnswer(call -> identity.actor.get().user());
            return account;
        }
        @Bean(destroyMethod="close") jakarta.validation.ValidatorFactory validation() { return jakarta.validation.Validation.buildDefaultValidatorFactory(); }
        @Bean ProfileService validationService(AccountApi accounts, JdbcProfileRepository profiles, jakarta.validation.ValidatorFactory validation, UserWriteGuard guard) {
            return new ProfileService(accounts, profiles, validation.getValidator(), guard);
        }
        @Bean JdbcProfileContinuationRepository continuationStore(JdbcTemplate jdbc) { return new JdbcProfileContinuationRepository(jdbc, JsonMapper.builder().findAndAddModules().build()); }
        @Bean ProfileOriginalTransfer originalTransfer(JdbcPdfOriginalRepository originals) { return new ProfileOriginalTransferService(originals); }
        @Bean ProfileContinuationService continuations(AccountApi accounts, UserWriteGuard guard, JdbcProfileRepository profiles, ProfileService validation,
                ObjectProvider<JdbcProfileContinuationRepository> store, ObjectProvider<ProfileOriginalTransfer> originals) {
            return new ProfileContinuationService(accounts, guard, profiles, validation, store, originals, Clock.systemUTC());
        }
        @Bean ProfileCleanupService cleanup(JdbcProfileRepository profiles, JdbcPdfOriginalRepository originals) {
            return new ProfileCleanupService(ProfileTestAccounts.user(() -> new CurrentUser("fixture-a", "test", "USER")), profiles, originals, ProfileTestAccounts.WRITABLE);
        }
    }

    @BeforeAll static void database() {
        String url = System.getenv("PROFILE_TEST_DB_URL");
        assertThat(url).as("Use an isolated profile_b_verify_* schema via PROFILE_TEST_DB_URL")
            .matches("jdbc:mysql://127\\.0\\.0\\.1:\\d+/profile_b_verify_[a-zA-Z0-9_]+(?:\\?.*)?");
        var source = new DriverManagerDataSource(url, System.getenv("PROFILE_TEST_DB_USER"), System.getenv("PROFILE_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(source).locations("classpath:db/migration/profile").cleanDisabled(true).load().migrate();
        context = new AnnotationConfigApplicationContext();
        context.registerBean(DataSource.class, () -> source);
        context.register(Transactions.class); context.refresh();
        jdbc = context.getBean(JdbcTemplate.class);
        profiles = context.getBean(JdbcProfileRepository.class);
        originals = context.getBean(JdbcPdfOriginalRepository.class);
        jdbc.execute("CREATE TABLE IF NOT EXISTS profile_fixture_user_write_guard (owner_id VARCHAR(100) PRIMARY KEY)");
    }
    @AfterAll static void close() { if (context != null) context.close(); }
    @BeforeEach void resetOnlyFixtureSchema() {
        jdbc.update("DELETE FROM profile_continuation_inspection");
        jdbc.update("DELETE FROM profile_continuation_transfer");
        jdbc.update("DELETE FROM profile_login_receipt");
        jdbc.update("DELETE FROM profile_guest_draft_history");
        jdbc.update("DELETE FROM profile_guest_draft");
        jdbc.update("DELETE FROM profile_pdf_original");
        jdbc.update("DELETE FROM profile_document_history");
        jdbc.update("DELETE FROM profile_document");
        jdbc.update("DELETE FROM profile_target_epoch");
        jdbc.update("DELETE FROM profile_fixture_user_write_guard");
        jdbc.update("INSERT INTO profile_fixture_user_write_guard (owner_id) VALUES ('fixture-a')");
    }
    private static ProfileDocument at(ProfileDocument document, long revision) {
        return new ProfileDocument(document.profileId(), revision, document.basics(), document.experiences(), document.preferences(), document.migrationKeys());
    }

    @Test void migrationsAndFreshRepositoryRestoreUnicodeNullsSourcesAndHistory() {
        var source = new ProfileDocument.Source(ProfileDocument.Origin.PDF_IMPORT, "负责前端页面，未注明技术栈。", "fixture-original");
        var entry = new ProfileDocument.Experience("fixture-fact", ProfileDocument.Module.PROJECT, "", "虚构课程项目", "", "", "", source.excerpt(), true, ProfileDocument.Mastery.UNSPECIFIED, source);
        var first = at(ProfileServiceTest.withEntries(ProfileServiceTest.complete(), List.of(entry)), 1);
        profiles.save("fixture-a", 0, first);
        var fresh = new JdbcProfileRepository(jdbc, JsonMapper.builder().findAndAddModules().build());
        assertThat(fresh.find("fixture-a")).contains(first);
        assertThat(fresh.find("Fixture-a")).isEmpty(); // Case-sensitive trusted owner IDs.
        var second = at(ProfileServiceTest.withEntries(first, List.of()), 2);
        profiles.save("fixture-a", 1, second);
        assertThat(fresh.find("fixture-a")).contains(second);
        assertThat(fresh.findRevision("fixture-a", 1)).contains(first);
    }

    @Test void concurrentSavesAllowOneWriterAndOneImmutableHistoryRevision() throws Exception {
        var first = at(ProfileServiceTest.complete(), 1); profiles.save("fixture-a", 0, first);
        var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> writer = () -> {
                ready.countDown(); if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Writer start timed out");
                try { profiles.save("fixture-a", 1, at(first, 2)); return true; }
                catch (ProfileException conflict) { assertThat(conflict.code()).isEqualTo("PROFILE_CONFLICT"); return false; }
            };
            var a = workers.submit(writer); var b = workers.submit(writer);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(profiles.find("fixture-a").orElseThrow().revision()).isEqualTo(2);
        assertThat(profiles.findRevision("fixture-a", 1)).contains(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM profile_document_history WHERE owner_id = ?", Integer.class, "fixture-a")).isEqualTo(2);
    }

    @Test void aFailedHistoryInsertRollsBackTheDocumentUpdate() {
        var first = at(ProfileServiceTest.complete(), 1); profiles.save("fixture-a", 0, first);
        jdbc.update("INSERT INTO profile_document_history (owner_id, revision, payload) VALUES (?, ?, ?)", "fixture-a", 2, "{}");
        assertThatThrownBy(() -> profiles.save("fixture-a", 1, at(first, 2))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(profiles.find("fixture-a")).contains(first);
    }

    @Test void originalDeleteAndTransactionalAccountCleanupRemainOwnerScoped() {
        var first = at(ProfileServiceTest.complete(), 1); profiles.save("fixture-a", 0, first);
        var second = at(ProfileDocument.empty(), 1); profiles.save("fixture-b", 0, second);
        var metadata = new PdfOriginal("fixture-file", "虚构.pdf", 3, 1, Instant.parse("2026-10-10T00:00:00Z"));
        byte[] content = {1, 2, 3}; originals.store("fixture-a", metadata, content); originals.store("fixture-b", metadata, content);
        assertThat(originals.read("Fixture-a", metadata.importId())).isEmpty();
        assertThat(originals.delete("fixture-a", metadata.importId())).isTrue();
        assertThat(profiles.findRevision("fixture-a", 1)).contains(first);
        originals.store("fixture-a", metadata, content);
        context.getBean(ProfileCleanupService.class).cleanupForAccountDeletion("fixture-a");
        assertThat(profiles.find("fixture-a")).isEmpty(); assertThat(profiles.findRevision("fixture-a", 1)).isEmpty();
        assertThat(originals.list("fixture-a")).isEmpty();
        assertThat(profiles.find("fixture-b")).contains(second);
        assertThat(originals.read("fixture-b", metadata.importId()).orElseThrow()).containsExactly(content);
    }
    @Test void failedAccountCleanupRollsBackOriginalAndHistoryDeletionTogether() {
        var first = at(ProfileServiceTest.complete(), 1); profiles.save("fixture-a", 0, first);
        var metadata = new PdfOriginal("fixture-file", "fixture.pdf", 3, 1, Instant.now());
        originals.store("fixture-a", metadata, new byte[] {1, 2, 3});
        // A fixture-only foreign key forces the final delete to fail without SUPER/trigger privileges.
        jdbc.execute("CREATE TABLE profile_fixture_cleanup_guard (owner_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY, FOREIGN KEY (owner_id) REFERENCES profile_document(owner_id))");
        jdbc.update("INSERT INTO profile_fixture_cleanup_guard (owner_id) VALUES (?)", "fixture-a");
        try {
            assertThatThrownBy(() -> context.getBean(ProfileCleanupService.class).cleanupForAccountDeletion("fixture-a"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(profiles.find("fixture-a")).contains(first);
            assertThat(profiles.findRevision("fixture-a", 1)).contains(first);
            assertThat(originals.read("fixture-a", metadata.importId())).isPresent();
        } finally { jdbc.execute("DROP TABLE profile_fixture_cleanup_guard"); }
    }
    @Test void guestOriginalNamespaceAndOwnershipTransferRemainIsolatedInMysql() {
        var metadata = new PdfOriginal("shared-file-id", "fixture.pdf", 3, 1, Instant.parse("2026-10-28T00:00:00Z"));
        originals.store(ProfileOwner.guest("same-owner"), metadata, new byte[]{1,2,3});
        originals.store(ProfileOwner.user("same-owner"), metadata, new byte[]{4,5,6});
        assertThat(originals.read(ProfileOwner.guest("same-owner"), metadata.importId()).orElseThrow()).containsExactly(1,2,3);
        originals.moveGuestOriginals("same-owner", "target-user");
        assertThat(originals.list(ProfileOwner.guest("same-owner"))).isEmpty();
        assertThat(originals.read(ProfileOwner.user("target-user"), metadata.importId()).orElseThrow()).containsExactly(1,2,3);
        assertThat(originals.read(ProfileOwner.user("same-owner"), metadata.importId()).orElseThrow()).containsExactly(4,5,6);
        originals.deleteAll(ProfileOwner.user("same-owner"));
        assertThat(originals.list(ProfileOwner.user("target-user"))).hasSize(1);
    }

    @Test void independentApplyAcquiresUserFenceBeforeMysqlCanFreezeAnOldEmptyTargetSnapshot() throws Exception {
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        var identity = context.getBean(Identity.class);
        var service = context.getBean(ProfileContinuationService.class);
        var guard = context.getBean(UserWriteGuard.class);
        var actor = CurrentActor.forUser(new CurrentUser("fixture-a", "test", "STUDENT"));
        identity.actor.set(CurrentActor.forGuest(new CurrentGuest("fixture-guest", Instant.now().plusSeconds(3600))));
        var draft = service.saveDraft(new SaveDraft(0, ProfileServiceTest.complete()));
        var receipt = service.issueReceipt(new ReceiptRequest(draft.profileId(), Long.toString(draft.revision())));
        identity.actor.set(actor);
        var review = service.claimReceipt(receipt.receipt());
        var mutated = new CountDownLatch(1); var allowCommit = new CountDownLatch(1); var applyWaiting = new CountDownLatch(1);
        var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        try (var workers = Executors.newFixedThreadPool(2)) {
            var writer = workers.submit(() -> transaction.executeWithoutResult(status -> {
                guard.requireActiveUserForWrite("fixture-a");
                profiles.save("fixture-a", 0, at(ProfileServiceTest.complete(), 1));
                profiles.delete("fixture-a"); // NONE:0 -> saved -> NONE:0, but generation advances twice.
                mutated.countDown();
                try { if (!allowCommit.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Commit release timed out"); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
            }));
            try {
                assertThat(mutated.await(5, TimeUnit.SECONDS)).isTrue();
                var apply = workers.submit(() -> {
                    identity.actor.set(actor); guard.beforeLock.set(applyWaiting);
                    try {
                        service.applyIndependent(review.transferId(), new ApplyRequest(review.inspectionId(), null));
                        return "COMPLETED";
                    } catch (ProfileException rejected) { return rejected.code(); }
                    finally { identity.actor.remove(); guard.beforeLock.remove(); }
                });
                assertThat(applyWaiting.await(5, TimeUnit.SECONDS)).isTrue();
                allowCommit.countDown(); writer.get(10, TimeUnit.SECONDS);
                assertThat(apply.get(10, TimeUnit.SECONDS)).isEqualTo("PROFILE_INSPECTION_STALE");
            } finally { allowCommit.countDown(); }
        } finally { identity.actor.remove(); }
        assertThat(profiles.find("fixture-a")).isEmpty();
        assertThat(profiles.generation("fixture-a")).isEqualTo(2);
        identity.actor.set(actor);
        try { assertThat(service.review(review.transferId()).completed()).isFalse(); }
        finally { identity.actor.remove(); }
    }
}
