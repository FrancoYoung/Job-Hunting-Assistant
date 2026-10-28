package com.jobassistant.modules.account;

import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.AccountWriteGuardService;
import com.jobassistant.modules.account.service.GuestIdentityService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** Isolated H2 row-lock/transaction checks; only STUDENT and GUEST fixtures, no business-module writes. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:guest_write_guard;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.deletion.worker-enabled=false"
})
@ActiveProfiles("account-test")
@Import(GuestWriteGuardTest.TimeConfiguration.class)
class GuestWriteGuardTest {
    private static final String GUEST = "guest_write_owner";
    private static final String USER = "guest_claim_target";
    private static final String TOKEN = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
    private static final Instant NOW = Instant.parse("2026-10-28T01:00:00Z");
    @Autowired AccountWriteGuard guard;
    @Autowired AccountRepository accounts;
    @Autowired GuestRepository guests;
    @Autowired GuestIdentityService identities;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired TestClock clock;

    @TestConfiguration static class TimeConfiguration {
        @Bean @Primary TestClock guestGuardClock() { return new TestClock(); }
    }

    @BeforeEach void seed() throws Exception {
        clock.set(NOW);
        jdbc.execute("CREATE TABLE IF NOT EXISTS account_guest_guard_fixture (guest_id VARCHAR(36) PRIMARY KEY, writes INT NOT NULL)");
        jdbc.update("DELETE FROM account_guest_guard_fixture");
        jdbc.update("DELETE FROM account_guest WHERE id=?", GUEST);
        jdbc.update("DELETE FROM account_user WHERE id=?", USER);
        jdbc.update("""
            INSERT INTO account_user (id,username,username_normalized,password_hash,role,status,
              auth_version,row_version,created_at,updated_at)
            VALUES (?,'guest_guard_student','guest_guard_student','TEST_ONLY','STUDENT','ACTIVE',1,1,?,?)
            """, USER, Timestamp.from(NOW), Timestamp.from(NOW));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(TOKEN.getBytes(StandardCharsets.US_ASCII)));
        jdbc.update("""
            INSERT INTO account_guest (id,token_hash,status,expires_at,bound_user_id,row_version,created_at)
            VALUES (?,?,'ACTIVE',?,NULL,1,?)
            """, GUEST, hash, Timestamp.from(NOW.plusSeconds(3600)), Timestamp.from(NOW));
        jdbc.update("INSERT INTO account_guest_guard_fixture (guest_id,writes) VALUES (?,0)", GUEST);
    }

    @Test void mandatoryTransactionAlsoRejectsDirectInvocationBeforeAnyDatabaseWrite() {
        assertThatThrownBy(() -> guard.requireActiveGuestForWrite(GUEST)).isInstanceOf(IllegalTransactionStateException.class);
        var directlyInvoked = new AccountWriteGuardService(accounts, guests, clock);
        assertThatThrownBy(() -> directlyInvoked.requireActiveGuestForWrite(GUEST)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(writes()).isZero();
    }

    @Test void activeGuestCanCommitAndGuardDoesNotChangeTheCasVersion() {
        transaction().executeWithoutResult(ignored -> {
            guard.requireActiveGuestForWrite(GUEST);
            write();
        });
        assertThat(writes()).isEqualTo(1);
        assertThat(guests.findById(GUEST).orElseThrow().rowVersion()).isEqualTo(1);
        assertThat(guests.findById(GUEST).orElseThrow().isActiveAt(clock.instant())).isTrue();
    }

    @Test void nullBlankAndMissingOwnersCannotWrite() {
        for (String id : new String[] { null, "", "  ", "missing_guest" }) {
            assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> {
                guard.requireActiveGuestForWrite(id);
                write();
            })).isInstanceOf(AccountException.class)
                .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("RESOURCE_NOT_FOUND"));
        }
        assertThat(writes()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = { "BOUND", "REVOKED", "EXPIRED", "EXPIRY_BOUNDARY" })
    void inactiveBoundRevokedAndExpiredOwnersCannotWrite(String state) {
        if (state.equals("BOUND")) jdbc.update("UPDATE account_guest SET status='BOUND',bound_user_id=? WHERE id=?", USER, GUEST);
        else if (state.equals("REVOKED")) jdbc.update("UPDATE account_guest SET status='REVOKED' WHERE id=?", GUEST);
        else jdbc.update("UPDATE account_guest SET expires_at=? WHERE id=?",
            Timestamp.from(state.equals("EXPIRED") ? NOW.minusSeconds(1) : NOW), GUEST);
        assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> {
            guard.requireActiveGuestForWrite(GUEST);
            write();
        })).isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("GUEST_NOT_WRITABLE"));
        assertThat(writes()).isZero();
    }

    @Test void expiryBetweenEntryAndBeforeCommitRollsBackTheBusinessWrite() {
        Instant expiry = guests.findById(GUEST).orElseThrow().expiresAt();
        assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> {
            guard.requireActiveGuestForWrite(GUEST);
            write();
            clock.set(expiry);
        })).isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("GUEST_NOT_WRITABLE"));
        assertThat(writes()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = { "CLAIM", "REVOKE" })
    void ordinaryGuestPermissionCannotBeConsumedByABindingOrRevocationInTheSameTransaction(String transition) {
        assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> {
            guard.requireActiveGuestForWrite(GUEST);
            write();
            if (transition.equals("CLAIM")) assertThat(guests.bindActive(GUEST, USER, 1, clock.instant())).isTrue();
            else assertThat(guests.revokeActive(GUEST, 1)).isTrue();
        })).isInstanceOf(AccountException.class);
        assertThat(writes()).isZero();
        assertThat(guests.findById(GUEST).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(guests.findById(GUEST).orElseThrow().boundUserId()).isNull();
    }

    @Test void claimLocksUserThenGuestAndWaitsForAnAlreadyAuthorizedGuestWrite() throws Exception {
        CountDownLatch writing = new CountDownLatch(1), releaseWrite = new CountDownLatch(1);
        CountDownLatch attemptingClaim = new CountDownLatch(1), guestLockedByClaim = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var business = executor.submit(() -> transaction().executeWithoutResult(ignored -> {
                guard.requireActiveGuestForWrite(GUEST);
                writing.countDown(); await(releaseWrite);
                write();
            }));
            assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
            var claim = executor.submit(() -> transaction().executeWithoutResult(ignored -> {
                // Match the real A claim order: account -> guest -> continuation/business rows.
                guard.requireActiveUserForWrite(USER);
                attemptingClaim.countDown();
                var source = guests.findByIdForUpdate(GUEST).orElseThrow();
                guestLockedByClaim.countDown();
                assertThat(source.isActiveAt(clock.instant())).isTrue();
                assertThat(writes()).isEqualTo(1);
                assertThat(guests.bindActive(GUEST, USER, source.rowVersion(), clock.instant())).isTrue();
            }));
            try {
                assertThat(attemptingClaim.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(guestLockedByClaim.await(100, TimeUnit.MILLISECONDS)).isFalse();
            } finally { releaseWrite.countDown(); }
            business.get(5, TimeUnit.SECONDS); claim.get(5, TimeUnit.SECONDS);
        }
        assertThat(guests.findById(GUEST).orElseThrow().status()).isEqualTo("BOUND");
        assertThat(writes()).isEqualTo(1);
        assertGuestWriteRejected();
    }

    @Test void actualLogoutRevocationWaitsForTheGuestWriteAndPreventsLaterWrites() throws Exception {
        CountDownLatch writing = new CountDownLatch(1), releaseWrite = new CountDownLatch(1);
        CountDownLatch attemptingRevoke = new CountDownLatch(1), revoked = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var business = executor.submit(() -> transaction().executeWithoutResult(ignored -> {
                guard.requireActiveGuestForWrite(GUEST);
                writing.countDown(); await(releaseWrite); write();
            }));
            assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
            var revoke = executor.submit(() -> {
                attemptingRevoke.countDown();
                identities.revokeCurrentGuest(cookieRequest(), new MockHttpServletResponse());
                revoked.countDown();
                return writes();
            });
            try {
                assertThat(attemptingRevoke.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(revoked.await(100, TimeUnit.MILLISECONDS)).isFalse();
            } finally { releaseWrite.countDown(); }
            business.get(5, TimeUnit.SECONDS);
            assertThat(revoke.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertThat(guests.findById(GUEST).orElseThrow().status()).isEqualTo("REVOKED");
        assertGuestWriteRejected();
    }

    @ParameterizedTest
    @ValueSource(strings = { "CLAIM", "REVOKE" })
    void queuedGuestWriteWaitsForAWinningTransitionThenRejectsItsOldIdentity(String transition) throws Exception {
        CountDownLatch changed = new CountDownLatch(1), releaseTransition = new CountDownLatch(1);
        CountDownLatch attemptingWrite = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var transitionTask = executor.submit(() -> transaction().executeWithoutResult(ignored -> {
                if (transition.equals("CLAIM")) {
                    guard.requireActiveUserForWrite(USER);
                    var guest = guests.findByIdForUpdate(GUEST).orElseThrow();
                    assertThat(guests.bindActive(GUEST, USER, guest.rowVersion(), clock.instant())).isTrue();
                } else identities.revokeCurrentGuest(cookieRequest(), new MockHttpServletResponse());
                changed.countDown(); await(releaseTransition);
            }));
            assertThat(changed.await(5, TimeUnit.SECONDS)).isTrue();
            var business = executor.submit(() -> {
                attemptingWrite.countDown();
                try {
                    transaction().executeWithoutResult(ignored -> { guard.requireActiveGuestForWrite(GUEST); write(); });
                    return "COMMITTED";
                } catch (AccountException rejected) { return rejected.code(); }
            });
            try {
                assertThat(attemptingWrite.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(business.isDone()).isFalse();
            } finally { releaseTransition.countDown(); }
            transitionTask.get(5, TimeUnit.SECONDS);
            assertThat(business.get(5, TimeUnit.SECONDS)).isEqualTo("GUEST_NOT_WRITABLE");
        }
        assertThat(writes()).isZero();
    }

    private void assertGuestWriteRejected() {
        assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> {
            guard.requireActiveGuestForWrite(GUEST); write();
        })).isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("GUEST_NOT_WRITABLE"));
    }
    private TransactionTemplate transaction() { return new TransactionTemplate(manager); }
    private int writes() { return jdbc.queryForObject("SELECT writes FROM account_guest_guard_fixture WHERE guest_id=?", Integer.class, GUEST); }
    private void write() { jdbc.update("UPDATE account_guest_guard_fixture SET writes=writes+1 WHERE guest_id=?", GUEST); }
    private static MockHttpServletRequest cookieRequest() {
        var request = new MockHttpServletRequest(); request.setCookies(new Cookie(GuestIdentityService.COOKIE_NAME, TOKEN)); return request;
    }
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Guest guard test barrier timed out");
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
    }
    static final class TestClock extends Clock {
        private final AtomicReference<Instant> current = new AtomicReference<>(NOW);
        void set(Instant value) { current.set(value); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return current.get(); }
    }
}
