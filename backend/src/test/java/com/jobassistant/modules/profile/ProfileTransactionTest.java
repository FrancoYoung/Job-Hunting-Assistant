package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;
import tools.jackson.databind.json.JsonMapper;
import javax.sql.DataSource;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** H2 exercises B's transaction proxies and lease rollback, not MySQL migration compatibility. */
class ProfileTransactionTest {
    @TestConfiguration @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean DataSource dataSource() { return new DriverManagerDataSource("jdbc:h2:mem:profile_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean JdbcProfileRepository documents(JdbcTemplate jdbc) { return new JdbcProfileRepository(jdbc, JsonMapper.builder().findAndAddModules().build()); }
        @Bean JdbcPdfOriginalRepository originals(JdbcTemplate jdbc) { return new JdbcPdfOriginalRepository(jdbc); }
        @Bean AtomicBoolean leaseValid() { return new AtomicBoolean(true); }
        @Bean AccountWriteGuard guard() {
            return new AccountWriteGuard() {
                public void requireActiveUserForWrite(String owner) { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); }
                public void requireActiveGuestForWrite(String owner) { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); }
            };
        }
        @Bean(destroyMethod = "close") jakarta.validation.ValidatorFactory validation() { return Validation.buildDefaultValidatorFactory(); }
        @Bean ProfileService profiles(JdbcProfileRepository documents, jakarta.validation.ValidatorFactory validation, AccountWriteGuard guard) {
            return new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("fixture-a", "test", "STUDENT")), documents, validation.getValidator(), guard);
        }
        @Bean PdfOriginalService originalService(ProfileService profiles, JdbcPdfOriginalRepository originals) { return new PdfOriginalService(profiles, originals); }
        @Bean AccountDeletionAuthority authority(AtomicBoolean leaseValid) {
            var authority = mock(AccountDeletionAuthority.class);
            doAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                if (!leaseValid.get()) throw new SecurityException("Fixture grant expired");
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void beforeCommit(boolean readOnly) { if (!leaseValid.get()) throw new SecurityException("Fixture grant expired before commit"); }
                });
                return null;
            }).when(authority).lockForWrite(any(), eq("profile"), any());
            return authority;
        }
        @Bean ProfileAccountDeletionParticipant deletion(AccountDeletionAuthority authority, JdbcProfileRepository documents, JdbcPdfOriginalRepository originals) {
            return new ProfileAccountDeletionParticipant(authority, documents, originals);
        }
    }
    private AnnotationConfigApplicationContext context() {
        var context = new AnnotationConfigApplicationContext(Config.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        jdbc.execute("CREATE TABLE profile_document (owner_id VARCHAR(100) PRIMARY KEY, profile_id VARCHAR(100) UNIQUE, revision BIGINT, payload CLOB)");
        jdbc.execute("CREATE TABLE profile_document_history (owner_id VARCHAR(100), revision BIGINT, payload CLOB, PRIMARY KEY(owner_id,revision))");
        jdbc.execute("CREATE TABLE profile_target_epoch (owner_id VARCHAR(100) PRIMARY KEY, generation BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE profile_pdf_original (owner_kind VARCHAR(8) DEFAULT 'USER', owner_id VARCHAR(100), import_id VARCHAR(100), file_name VARCHAR(200), file_size BIGINT, page_count INT, created_at TIMESTAMP, content BLOB, PRIMARY KEY(owner_kind,owner_id,import_id))");
        return context;
    }
    @Test void actualWriteProxiesProvideTheTransactionRequiredByAsGuard() {
        try (var context = context()) {
            var profiles = context.getBean(ProfileService.class);
            var saved = profiles.save(ProfileServiceTest.complete(), 0);
            assertThat(saved.revision()).isEqualTo(1);
            var originals = context.getBean(PdfOriginalService.class);
            var file = originals.store("fixture.pdf", new byte[]{1,2,3}, 1);
            originals.delete(file.importId());
            assertThat(originals.list()).isEmpty();
        }
    }
    @Test void expiringDeletionLeaseRollsBackOriginalsAndHistoryAtCommit() {
        try (var context = context()) {
            var profiles = context.getBean(ProfileService.class); profiles.save(ProfileServiceTest.complete(), 0);
            var originals = context.getBean(PdfOriginalService.class); var file = originals.store("fixture.pdf", new byte[]{1,2,3}, 1);
            var grant = new DeletionTaskContext.Issuer().issue("fixture-deletion", "fixture-a", "profile", DeletionPhase.CLEANUP, "lease", 1, Instant.now().plusSeconds(60));
            var authority = context.getBean(AccountDeletionAuthority.class);
            var valid = context.getBean(AtomicBoolean.class);
            when(authority.sourceGuestIds(grant, "profile")).thenAnswer(call -> { valid.set(false); return java.util.List.of(); });
            assertThatThrownBy(() -> context.getBean(ProfileAccountDeletionParticipant.class).cleanup(grant)).isInstanceOf(SecurityException.class);
            assertThat(profiles.getSnapshotAt("fixture-a", 1).facts()).isNotEmpty();
            assertThat(originals.read(file.importId())).containsExactly(1,2,3);
        }
    }
}
