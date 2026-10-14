package com.jobassistant.modules.account;

import com.jobassistant.modules.account.bootstrap.AdminBootstrapService;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.AuthenticationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import java.time.Clock;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:admin_bootstrap;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account"
})
@ActiveProfiles("account-test")
@Import(AdminBootstrapServiceTest.TestBootstrap.class)
class AdminBootstrapServiceTest {
    private static final String PASSWORD = "correct horse battery staple";
    @Autowired AdminBootstrapService bootstrap;
    @Autowired AuthenticationService authentication;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;

    /** Test only imports the transactional service; it does not activate the process-closing runner. */
    @TestConfiguration static class TestBootstrap {
        @Bean AdminBootstrapService bootstrapForTest(AccountRepository accounts, AuthenticationService authentication, Clock clock) {
            return new AdminBootstrapService(accounts, authentication, clock);
        }
    }

    @BeforeEach void clearAccounts() {
        jdbc.update("DELETE FROM account_audit_event");
        jdbc.update("DELETE FROM account_user");
    }

    @Test void createsFirstAdministratorOnlyWithValidatedCredentialsAndAudit() {
        var administrator = bootstrap.initialize(" FIRST_ADMIN ", PASSWORD);
        assertThat(administrator.username()).isEqualTo("first_admin");
        assertThat(administrator.role()).isEqualTo("ADMIN");
        assertThat(administrator.status()).isEqualTo("ACTIVE");
        assertThat(administrator.rowVersion()).isEqualTo(2);
        assertThat(passwords.matches(PASSWORD, jdbc.queryForObject("SELECT password_hash FROM account_user", String.class))).isTrue();
        assertThat(jdbc.queryForObject("SELECT action FROM account_audit_event", String.class)).isEqualTo("BOOTSTRAP_ADMIN");
        assertThat(jdbc.queryForObject("SELECT actor_id FROM account_audit_event", String.class)).isNull();
    }

    @Test void refusesSecondInitializationEvenForDifferentUsername() {
        bootstrap.initialize("first_admin", PASSWORD);
        assertThatThrownBy(() -> bootstrap.initialize("second_admin", "another correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("BOOTSTRAP_NOT_ALLOWED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_event", Integer.class)).isEqualTo(1);
    }

    @Test void existingStudentUsernameIsNeverPromotedOrOverwritten() {
        authentication.register("existing_user", PASSWORD);
        assertThatThrownBy(() -> bootstrap.initialize(" EXISTING_USER ", "different correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("USERNAME_TAKEN"));
        assertThat(jdbc.queryForObject("SELECT role FROM account_user", String.class)).isEqualTo("STUDENT");
        assertThat(passwords.matches(PASSWORD, jdbc.queryForObject("SELECT password_hash FROM account_user", String.class))).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_event", Integer.class)).isZero();
    }

    @Test void invalidCredentialsDoNotLeavePartialStudentOrAdministrator() {
        assertThatThrownBy(() -> bootstrap.initialize("first_admin", "short"))
            .isInstanceOf(AccountException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();
    }

    @Test void auditFailureRollsBackAccountCreationAndPromotion() {
        jdbc.execute("ALTER TABLE account_audit_event ADD CONSTRAINT ck_test_no_bootstrap CHECK (action <> 'BOOTSTRAP_ADMIN')");
        try {
            assertThatThrownBy(() -> bootstrap.initialize("first_admin", PASSWORD))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_event", Integer.class)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE account_audit_event DROP CONSTRAINT ck_test_no_bootstrap");
        }
    }

    @Test void concurrentInitializationCreatesExactlyOneAdministrator() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> initializeAfterBarrier(start, "first_admin"));
            var second = workers.submit(() -> initializeAfterBarrier(start, "second_admin"));
            assertThat(java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder("CREATED", "BOOTSTRAP_NOT_ALLOWED");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user WHERE role='ADMIN'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isEqualTo(1);
    }

    private String initializeAfterBarrier(CyclicBarrier start, String username) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            bootstrap.initialize(username, PASSWORD);
            return "CREATED";
        } catch (AccountException rejected) {
            return rejected.code();
        }
    }
}
