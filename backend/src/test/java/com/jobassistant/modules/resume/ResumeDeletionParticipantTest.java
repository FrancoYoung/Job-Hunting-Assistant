package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.orchestration.AccountDeletionAuthority;
import com.jobassistant.modules.account.api.orchestration.DeletionParticipantResult;
import com.jobassistant.modules.account.api.orchestration.DeletionPhase;
import com.jobassistant.modules.account.api.orchestration.DeletionTaskContext;
import com.jobassistant.modules.resume.repository.ResumeRepository;
import com.jobassistant.modules.resume.service.ResumeDeletionParticipant;
import com.jobassistant.modules.resume.service.ResumePhotoService;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Real H2 transactions with a deliberately fake authority/repository fixture.
 * Verifies D's call order and rollback, not A's persisted lease checks or MySQL SQL compatibility.
 */
class ResumeDeletionParticipantTest {
    private static final String OWNER = "student-one";
    private static final String OTHER = "student-two";
    private final List<String> events = new ArrayList<>();
    private final DeletionTaskContext.Issuer issuer = new DeletionTaskContext.Issuer();
    private HikariDataSource source;
    private JdbcTemplate jdbc;
    private MutableClock clock;
    private FixtureRepository repository;
    private ResumeDeletionParticipant participant;

    @BeforeEach void setup() {
        events.clear();
        source = new HikariDataSource();
        source.setJdbcUrl("jdbc:h2:mem:resume_cleanup_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        source.setUsername("sa"); source.setPassword("");
        source.setMaximumPoolSize(2); source.setMinimumIdle(1);
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE resume_cleanup_fixture(id VARCHAR(128) PRIMARY KEY, owner_id VARCHAR(128), kind VARCHAR(16), state VARCHAR(16), body VARCHAR(128))");
        for (String owner : List.of(OWNER, OTHER)) {
            for (String kind : List.of("DOCUMENT", "REVISION", "OPERATION", "TASK")) {
                jdbc.update("INSERT INTO resume_cleanup_fixture VALUES(?,?,?,?,?)", owner + ":" + kind,
                    owner, kind, kind.equals("TASK") ? "READY" : "ACTIVE", "fictional-" + kind);
            }
        }
        clock = new MutableClock();
        repository = new FixtureRepository();
        participant = new ResumeDeletionParticipant(repository, new FixtureAuthority(),
            new DataSourceTransactionManager(source), clock);
    }

    @AfterEach void close() { if (source != null) source.close(); }

    private DeletionTaskContext grant(DeletionPhase phase) {
        return issuer.issue("delete-1", OWNER, "resume", phase, "claim-1", 1, clock.instant().plusSeconds(60));
    }

    private List<java.util.Map<String, Object>> rows() {
        return jdbc.queryForList("SELECT * FROM resume_cleanup_fixture ORDER BY id");
    }

    private String state(String owner, String kind) {
        return jdbc.queryForObject("SELECT state FROM resume_cleanup_fixture WHERE owner_id=? AND kind=?", String.class, owner, kind);
    }

    @Test void invalidSignatureAndExpiredGrantFailBeforeAnyResumeWrite() {
        var before = rows();
        for (DeletionPhase phase : List.of(DeletionPhase.PREPARE, DeletionPhase.CLEANUP)) {
            var forged = new DeletionTaskContext.Issuer().issue("delete-1", OWNER, "resume", phase,
                "claim-1", 1, clock.instant().plusSeconds(60));
            var expired = issuer.issue("delete-1", OWNER, "resume", phase,
                "claim-1", 1, clock.instant().minusSeconds(1));
            for (var context : List.of(forged, expired)) {
                events.clear();
                assertThatThrownBy(() -> {
                    if (phase == DeletionPhase.PREPARE) participant.prepare(context);
                    else participant.cleanup(context);
                }).isInstanceOf(SecurityException.class);
                assertThat(events).containsExactly("authorize:" + phase);
                assertThat(rows()).isEqualTo(before);
            }
        }
    }

    @Test void wrongModuleAndWrongPhaseDoNotAuthorizeCleanup() {
        var before = rows();
        var otherModule = issuer.issue("delete-1", OWNER, "aitools", DeletionPhase.CLEANUP,
            "claim-1", 1, clock.instant().plusSeconds(60));
        for (var context : List.of(otherModule, grant(DeletionPhase.PREPARE))) {
            events.clear();
            assertThatThrownBy(() -> participant.cleanup(context)).isInstanceOf(SecurityException.class);
            assertThat(events).containsExactly("authorize:CLEANUP");
            assertThat(rows()).isEqualTo(before);
        }
    }

    @Test void prepareAuthorizesInsideTransactionBeforeIsolatingDocumentsAndTasks() {
        assertThat(participant.prepare(grant(DeletionPhase.PREPARE)).state())
            .isEqualTo(DeletionParticipantResult.State.COMPLETED);
        assertThat(events).containsExactly("authorize:PREPARE", "prepare:" + OWNER);
        assertThat(state(OWNER, "DOCUMENT")).isEqualTo("DELETED");
        assertThat(state(OWNER, "TASK")).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT body FROM resume_cleanup_fixture WHERE owner_id=? AND kind='TASK'", String.class, OWNER)).isNull();
        assertThat(jdbc.queryForObject("SELECT body FROM resume_cleanup_fixture WHERE owner_id=? AND kind='REVISION'", String.class, OWNER))
            .isEqualTo("fictional-REVISION");
        assertThat(state(OTHER, "DOCUMENT")).isEqualTo("ACTIVE");
        assertThat(state(OTHER, "TASK")).isEqualTo("READY");
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @Test void cleanupInspectsStorageAndRepeatsSafelyWithoutTouchingOtherOwner() {
        var context = grant(DeletionPhase.CLEANUP);
        for (int attempt = 0; attempt < 2; attempt++) {
            events.clear();
            assertThat(participant.cleanup(context).state()).isEqualTo(DeletionParticipantResult.State.COMPLETED);
            assertThat(events).containsExactly("authorize:CLEANUP", "delete:" + OWNER, "count:" + OWNER);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_cleanup_fixture WHERE owner_id=?", Integer.class, OWNER)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_cleanup_fixture WHERE owner_id=?", Integer.class, OTHER)).isEqualTo(4);
        }
    }

    @Test void incompleteCleanupRollsBackAndNeverReportsCompletion() {
        var before = rows();
        repository.leaveRevision = true;
        assertThatThrownBy(() -> participant.cleanup(grant(DeletionPhase.CLEANUP)))
            .isInstanceOf(IllegalStateException.class).hasMessage("Resume cleanup incomplete");
        assertThat(events).containsExactly("authorize:CLEANUP", "delete:" + OWNER, "count:" + OWNER);
        assertThat(rows()).isEqualTo(before);
    }

    @Test void expiryBeforeTransactionCommitRollsBackPreparation() {
        var before = rows();
        repository.expireDuringPrepare = true;
        assertThatThrownBy(() -> participant.prepare(grant(DeletionPhase.PREPARE))).isInstanceOf(SecurityException.class);
        assertThat(events).containsExactly("authorize:PREPARE", "prepare:" + OWNER);
        assertThat(rows()).isEqualTo(before);
    }

    @Test void privatePhotoWorkKeepsPreparationAndCleanupInProgressUntilActuallyFinished() {
        var photos = mock(ResumePhotoService.class); ReflectionTestUtils.setField(participant, "photoJobs", photos);
        when(photos.cancelOwner(OWNER)).thenReturn(false);
        assertThat(participant.prepare(grant(DeletionPhase.PREPARE)).state()).isEqualTo(DeletionParticipantResult.State.IN_PROGRESS);
        assertThat(state(OWNER, "DOCUMENT")).isEqualTo("DELETED");
        events.clear(); var quarantined = rows();
        assertThat(participant.cleanup(grant(DeletionPhase.CLEANUP)).state()).isEqualTo(DeletionParticipantResult.State.IN_PROGRESS);
        assertThat(events).isEmpty(); assertThat(rows()).isEqualTo(quarantined);
        when(photos.cancelOwner(OWNER)).thenReturn(true);
        assertThat(participant.cleanup(grant(DeletionPhase.CLEANUP)).state()).isEqualTo(DeletionParticipantResult.State.COMPLETED);
        assertThat(events).containsExactly("authorize:CLEANUP", "delete:" + OWNER, "count:" + OWNER);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_cleanup_fixture WHERE owner_id=?", Integer.class, OTHER)).isEqualTo(4);
        verify(photos, times(3)).cancelOwner(OWNER);
    }

    @Test void forgedDeletionAuthorityCannotCancelAnotherOwnersPhotoCalls() {
        var photos = mock(ResumePhotoService.class); ReflectionTestUtils.setField(participant, "photoJobs", photos);
        var before = rows();
        for (DeletionPhase phase : List.of(DeletionPhase.PREPARE, DeletionPhase.CLEANUP)) {
            var forged = new DeletionTaskContext.Issuer().issue("forged", OWNER, "resume", phase, "claim", 1, clock.instant().plusSeconds(60));
            assertThatThrownBy(() -> {
                if (phase == DeletionPhase.PREPARE) participant.prepare(forged); else participant.cleanup(forged);
            }).isInstanceOf(SecurityException.class);
        }
        verifyNoInteractions(photos); assertThat(rows()).isEqualTo(before);
    }

    private final class FixtureAuthority implements AccountDeletionAuthority {
        @Override public void requireValid(DeletionTaskContext context, String module, DeletionPhase phase) {
            if (context == null || !issuer.verifies(context) || !"resume".equals(module)
                    || !module.equals(context.module()) || phase != context.phase()
                    || !context.expiresAt().isAfter(clock.instant()))
                throw new SecurityException("Deletion authorization rejected");
        }
        @Override public void lockForWrite(DeletionTaskContext context, String module, DeletionPhase phase) {
            events.add("authorize:" + phase);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            requireValid(context, module, phase);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void beforeCommit(boolean readOnly) { requireValid(context, module, phase); }
            });
        }
        @Override public List<String> sourceGuestIds(DeletionTaskContext context, String module) {
            lockForWrite(context, module, context.phase());
            return List.of();
        }
    }

    private final class FixtureRepository extends ResumeRepository {
        private boolean leaveRevision;
        private boolean expireDuringPrepare;
        private FixtureRepository() { super(ResumeDeletionParticipantTest.this.jdbc); }
        @Override public void prepareOwnerDeletion(String owner, Instant time) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("prepare:" + owner);
            jdbc.update("UPDATE resume_cleanup_fixture SET state='DELETED',body=NULL WHERE owner_id=? AND kind='DOCUMENT'", owner);
            jdbc.update("UPDATE resume_cleanup_fixture SET state='CANCELLED',body=NULL WHERE owner_id=? AND kind='TASK'", owner);
            if (expireDuringPrepare) clock.value = clock.value.plusSeconds(120);
        }
        @Override public void deleteOwner(String owner) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("delete:" + owner);
            jdbc.update("DELETE FROM resume_cleanup_fixture WHERE owner_id=?" + (leaveRevision ? " AND kind<>'REVISION'" : ""), owner);
        }
        @Override public long countOwnerData(String owner) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("count:" + owner);
            return jdbc.queryForObject("SELECT COUNT(*) FROM resume_cleanup_fixture WHERE owner_id=?", Long.class, owner);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant value = Instant.parse("2026-10-28T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(value, zone); }
        @Override public Instant instant() { return value; }
    }
}
