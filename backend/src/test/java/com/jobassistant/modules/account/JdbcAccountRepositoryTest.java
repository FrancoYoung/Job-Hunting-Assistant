package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.repository.JdbcAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import java.time.Instant;
import java.sql.SQLException;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/** Real SQL/unique-constraint checks on H2 MySQL mode; production MySQL remains a separate check. */
class JdbcAccountRepositoryTest {
    private JdbcAccountRepository repository;
    private JdbcClient jdbc;
    private SingleConnectionDataSource source;

    @BeforeEach
    void initializeDatabase() {
        // Keep H2's migration session alive: IN CHECK comparisons retain that session in H2 2.4.
        // Production uses a connection pool, and this test keeps all real database constraints enabled.
        source = new SingleConnectionDataSource(
            "jdbc:h2:mem:account_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "", true
        );
        ResourceDatabasePopulator migration = new ResourceDatabasePopulator(new ClassPathResource(
            "db/migration/account/V202610101148531__create_account_user.sql"
        ));
        migration.execute(source);
        jdbc = JdbcClient.create(source);
        repository = new JdbcAccountRepository(jdbc);
    }

    @AfterEach
    void closeDatabase() {
        source.destroy();
    }

    @Test
    void persistsAndReadsAccountWithoutConflatingUsernameAndId() {
        AccountUser user = account("student_one", "STUDENT", "ACTIVE");
        repository.insert(user);
        assertThat(repository.findById(user.userId())).contains(user);
        assertThat(repository.findByUsernameNormalized(user.usernameNormalized())).contains(user);
        assertThat(repository.findByUsernameNormalized("missing")).isEmpty();
        assertThat(repository.findById("missing")).isEmpty();
    }

    @Test
    void databaseRejectsDuplicateNormalizedUsernameAndKeepsOriginalRow() {
        AccountUser original = account("student_one", "STUDENT", "ACTIVE");
        repository.insert(original);
        assertThatThrownBy(() -> repository.insert(account("student_one", "STUDENT", "ACTIVE")))
            .isInstanceOf(DuplicateKeyException.class);
        assertThat(repository.findByUsernameNormalized("student_one")).contains(original);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM account_user").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void databaseRejectsUnknownRoleAndAccountStatus() {
        assertThatThrownBy(() -> repository.insert(account("student_one", "SUPERUSER", "ACTIVE")))
            .isInstanceOf(DataIntegrityViolationException.class)
            .satisfies(error -> assertThat(((SQLException) error.getCause()).getSQLState()).isEqualTo("23513"));
        assertThatThrownBy(() -> repository.insert(account("student_two", "STUDENT", "ENABLED")))
            .isInstanceOf(DataIntegrityViolationException.class)
            .satisfies(error -> assertThat(((SQLException) error.getCause()).getSQLState()).isEqualTo("23513"));
    }

    @Test
    void hostileLookupIsBoundParameterRatherThanSql() {
        repository.insert(account("student_one", "STUDENT", "ACTIVE"));
        assertThat(repository.findByUsernameNormalized("' OR 1=1 --")).isEmpty();
        assertThat(repository.findById("' OR 1=1 --")).isEmpty();
    }

    private static AccountUser account(String username, String role, String status) {
        Instant now = Instant.parse("2026-10-10T11:00:00.123456Z");
        return new AccountUser(UUID.randomUUID().toString(), username, username, "{argon2}example_hash",
            role, status, 1, 1, now, now);
    }
}
