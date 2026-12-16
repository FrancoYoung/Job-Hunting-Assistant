package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.repository.MysqlResumeStore;
import com.jobassistant.modules.resume.service.ResumeException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.core.io.ClassPathResource;
import static org.assertj.core.api.Assertions.*;

class MysqlResumeStoreTest {
    @Test void onlyCurrentUnexpiredLeaseCanPublishAfterServiceRestart() throws Exception {
        String url = System.getenv("RESUME_TEST_MYSQL_URL");
        var dataSource = url == null || url.isBlank()
            ? new DriverManagerDataSource("jdbc:h2:mem:lease_" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
            : new DriverManagerDataSource(url, System.getenv("RESUME_TEST_MYSQL_USER"), System.getenv("RESUME_TEST_MYSQL_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        if (url == null || url.isBlank()) {
            for (String file : java.util.List.of("V202611021900004__resume_documents.sql", "V202611251130004__resume_confirmation_lease.sql")) {
                try (var stream = new ClassPathResource("db/migration/resume/" + file).getInputStream()) {
                    jdbc.execute(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        } else {
            org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration/account", "classpath:db/migration/profile", "classpath:db/migration/jobs",
                    "classpath:db/migration/resume", "classpath:db/migration/aitools").load().migrate();
        }
        String id = java.util.UUID.randomUUID().toString(), owner = "fixture-" + id;
        var store = new MysqlResumeStore(jdbc);
        var start = java.time.Instant.parse("2026-11-25T00:00:00Z");
        store.save(id, owner, 0, "base");
        assertThat(store.reserveConfirmation(id, "t", "first", start, start.plusSeconds(60))).isTrue();
        var restarted = new MysqlResumeStore(jdbc);
        assertThat(restarted.reserveConfirmation(id, "t", "second", start.plusSeconds(59), start.plusSeconds(180))).isFalse();
        assertThatThrownBy(() -> restarted.saveConfirmed(id, owner, 1, "old candidate", "t", "first", start.plusSeconds(60)))
            .isInstanceOfSatisfying(ResumeException.class, error -> assertThat(error.code).isEqualTo("RESUME_CONFIRMING"));
        assertThat(restarted.reserveConfirmation(id, "t", "second", start.plusSeconds(60), start.plusSeconds(180))).isTrue();
        store.releaseConfirmation(id, "t", "first");
        assertThatThrownBy(() -> store.saveConfirmed(id, owner, 1, "old candidate", "t", "first", start.plusSeconds(61)))
            .isInstanceOf(ResumeException.class);
        assertThat(restarted.find(id, owner).orElseThrow().revision()).isOne();
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));
        assertThatThrownBy(() -> transaction.execute(status ->
            restarted.saveConfirmed(id, owner, 9, "stale document", "t", "second", start.plusSeconds(61))))
            .isInstanceOfSatisfying(ResumeException.class, error -> assertThat(error.code).isEqualTo("RESUME_STALE"));
        assertThat(restarted.saveConfirmed(id, owner, 1, "new candidate", "t", "second", start.plusSeconds(61)).revision()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_confirmation_lease WHERE resume_id=?", Integer.class, id)).isZero();
        assertThat(store.reserveConfirmation(id, "later", "third", start, start.plusSeconds(60))).isTrue();
        store.deleteOwner(owner);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM resume_confirmation_lease WHERE resume_id=?", Integer.class, id)).isZero();
    }
    @Test void migrationCasPersistenceAndOwnerIsolation() throws Exception {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:resume_" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        try (var stream = new ClassPathResource("db/migration/resume/V202611021900004__resume_documents.sql").getInputStream()) { jdbc.execute(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)); }
        var store = new MysqlResumeStore(jdbc); var created = store.save("r1", "alice", 0, "one");
        var reloaded = new MysqlResumeStore(jdbc).find("r1", "alice").orElseThrow();
        assertThat(reloaded.id()).isEqualTo(created.id()); assertThat(reloaded.payload()).isEqualTo("one"); assertThat(reloaded.revision()).isEqualTo(created.revision());
        assertThat(store.find("r1", "bob")).isEmpty();
        store.save("r1", "alice", created.revision(), "two");
        assertThatThrownBy(() -> store.save("r1", "alice", created.revision(), "stale")).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> store.save("r1", "bob", 2, "forged")).isInstanceOf(ResumeException.class);
        store.save("r2", "bob", 0, "other"); store.deleteOwner("alice"); assertThat(store.list("alice")).isEmpty(); assertThat(store.list("bob")).hasSize(1);
    }
}
