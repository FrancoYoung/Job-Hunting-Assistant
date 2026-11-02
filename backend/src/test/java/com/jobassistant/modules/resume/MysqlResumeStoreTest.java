package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.repository.MysqlResumeStore;
import com.jobassistant.modules.resume.service.ResumeException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.core.io.ClassPathResource;
import static org.assertj.core.api.Assertions.*;

class MysqlResumeStoreTest {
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
