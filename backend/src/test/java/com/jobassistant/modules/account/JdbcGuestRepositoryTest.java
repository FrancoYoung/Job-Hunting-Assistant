package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.repository.JdbcGuestRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.*;

/** Real SQL constraints; this H2 MySQL-mode check does not replace production MySQL verification. */
class JdbcGuestRepositoryTest {
    private JdbcGuestRepository repository;
    private JdbcClient jdbc;
    private SingleConnectionDataSource source;

    @BeforeEach void initializeDatabase() {
        source = new SingleConnectionDataSource(
            "jdbc:h2:mem:guest_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "", true);
        new ResourceDatabasePopulator(new ClassPathResource(
            "db/migration/account/V202610101606171__create_account_guest.sql")).execute(source);
        jdbc = JdbcClient.create(source);
        repository = new JdbcGuestRepository(jdbc);
    }
    @AfterEach void closeDatabase() { source.destroy(); }

    @Test void persistsGuestHashAndServerIdentityWithoutAPlaintextTokenColumn() {
        AccountGuest guest = guest("a".repeat(64), "ACTIVE", null, 1);
        repository.insert(guest);
        assertThat(repository.findById(guest.guestId())).contains(guest);
        assertThat(repository.findByTokenHash(guest.tokenHash())).contains(guest);
        assertThat(repository.findByTokenHash("b".repeat(64))).isEmpty();
        assertThat(jdbc.sql("""
            SELECT column_name FROM information_schema.columns
            WHERE table_name = 'account_guest'
            """).query(String.class).list()).contains("token_hash").doesNotContain("token", "raw_token");
    }

    @Test void uniqueHashConstraintPreventsTwoOwnersForOneBearer() {
        AccountGuest original = guest("a".repeat(64), "ACTIVE", null, 1);
        repository.insert(original);
        assertThatThrownBy(() -> repository.insert(guest(original.tokenHash(), "ACTIVE", null, 1)))
            .isInstanceOf(DuplicateKeyException.class);
        assertThat(repository.findByTokenHash(original.tokenHash())).contains(original);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM account_guest").query(Long.class).single()).isEqualTo(1L);
    }

    @Test void statusBindingAndVersionConstraintsRemainEnforced() {
        assertThatThrownBy(() -> repository.insert(guest("a".repeat(64), "UNKNOWN", null, 1)))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.insert(guest("b".repeat(64), "ACTIVE", "user_demo_1", 1)))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.insert(guest("c".repeat(64), "BOUND", null, 1)))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.insert(guest("d".repeat(64), "ACTIVE", null, 0)))
            .isInstanceOf(DataIntegrityViolationException.class);
        AccountGuest bound = guest("e".repeat(64), "BOUND", "user_demo_1", 2);
        repository.insert(bound);
        assertThat(repository.findById(bound.guestId())).contains(bound);
        assertThat(bound.isActiveAt(Instant.parse("2026-10-11T01:00:00Z"))).isFalse();
    }

    @Test void hostileIdentityAndHashLookupsAreBoundParameters() {
        repository.insert(guest("a".repeat(64), "ACTIVE", null, 1));
        assertThat(repository.findById("' OR 1=1 --")).isEmpty();
        assertThat(repository.findByTokenHash("' OR 1=1 --")).isEmpty();
    }

    @Test void revocationRequiresTheExpectedVersionAndOnlyChangesAnActiveUnboundIdentity() {
        AccountGuest active = guest("a".repeat(64), "ACTIVE", null, 1);
        repository.insert(active);
        assertThat(repository.revokeActive(active.guestId(), 2)).isFalse();
        assertThat(repository.findById(active.guestId())).contains(active);
        assertThat(repository.revokeActive(active.guestId(), 1)).isTrue();
        AccountGuest revoked = repository.findById(active.guestId()).orElseThrow();
        assertThat(revoked.status()).isEqualTo("REVOKED");
        assertThat(revoked.rowVersion()).isEqualTo(2);
        assertThat(revoked.tokenHash()).isEqualTo(active.tokenHash());
        assertThat(repository.revokeActive(active.guestId(), 2)).isFalse();
        AccountGuest bound = guest("b".repeat(64), "BOUND", "user_demo_1", 1);
        repository.insert(bound);
        assertThat(repository.revokeActive(bound.guestId(), 1)).isFalse();
        assertThat(repository.findById(bound.guestId())).contains(bound);
    }

    private static AccountGuest guest(String tokenHash, String status, String boundUserId, long rowVersion) {
        Instant now = Instant.parse("2026-10-11T00:00:00.123456Z");
        return new AccountGuest(UUID.randomUUID().toString(), tokenHash, status, now.plusSeconds(7 * 86400), boundUserId, rowVersion, now);
    }
}
