package com.jobassistant.modules.account;

import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.service.AccountException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:write_guard;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.deletion.worker-enabled=false"
})
@ActiveProfiles("account-test")
class AccountWriteGuardTest {
    @Autowired AccountWriteGuard guard;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    private final String userId = "guard-user";
    @BeforeEach void seed() {
        jdbc.update("DELETE FROM account_user WHERE id=?", userId);
        jdbc.update("INSERT INTO account_user (id,username,username_normalized,password_hash,role,status,auth_version,row_version,created_at,updated_at) VALUES (?, 'guard_user','guard_user','TEST_ONLY','STUDENT','ACTIVE',1,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", userId);
    }
    @Test void cannotReleaseTheGuardBeforeTheBusinessWriteTransaction() {
        assertThatThrownBy(() -> guard.requireActiveUserForWrite(userId)).isInstanceOf(IllegalTransactionStateException.class);
    }
    @Test void missingDisabledAndDeletingOwnersAreRejectedInsideTheTransaction() {
        TransactionTemplate tx = new TransactionTemplate(manager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> guard.requireActiveUserForWrite("missing")))
            .isInstanceOf(AccountException.class).satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("RESOURCE_NOT_FOUND"));
        for (String state : java.util.List.of("DISABLED", "DELETING", "DELETED")) {
            jdbc.update("UPDATE account_user SET status=? WHERE id=?", state, userId);
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> guard.requireActiveUserForWrite(userId)))
                .isInstanceOf(AccountException.class);
        }
    }
    @Test void deletionTransitionWaitsUntilAnAuthorizedWriteCompletes() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        CountDownLatch deleting = new CountDownLatch(1);
        CountDownLatch attemptingDelete = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                guard.requireActiveUserForWrite(userId);
                writing.countDown();
                try {
                    if (!releaseWrite.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test write was not released");
                } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
                jdbc.update("UPDATE account_user SET row_version=row_version+1 WHERE id=?", userId);
            }));
            assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                attemptingDelete.countDown();
                jdbc.queryForObject("SELECT id FROM account_user WHERE id=? FOR UPDATE", String.class, userId);
                deleting.countDown();
                jdbc.update("UPDATE account_user SET status='DELETING' WHERE id=?", userId);
            }));
            try {
                assertThat(attemptingDelete.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(deleting.await(100, TimeUnit.MILLISECONDS)).isFalse();
            }
            finally { releaseWrite.countDown(); }
            first.get(5, TimeUnit.SECONDS); second.get(5, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT status FROM account_user WHERE id=?", String.class, userId)).isEqualTo("DELETING");
            assertThat(jdbc.queryForObject("SELECT row_version FROM account_user WHERE id=?", Long.class, userId)).isEqualTo(2L);
        }
    }
}
