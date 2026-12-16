package com.jobassistant.modules.jobs.repository;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.service.JobsException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@Profile("mysql")
public class MysqlJobsStore implements JobsStore {
    private final JdbcTemplate jdbc;
    private final RowMapper<Entry> row = (rs, n) -> new Entry(rs.getString("id"), rs.getString("owner_id"),
            rs.getLong("revision"), rs.getString("payload"), rs.getTimestamp("updated_at").toInstant());
    public MysqlJobsStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Optional<Entry> find(Kind kind, String id) {
        return jdbc.query("SELECT * FROM jobs_document WHERE kind=? AND id=?", row, kind.name(), id).stream().findFirst();
    }
    public List<Entry> list(Kind kind) {
        return jdbc.query("SELECT * FROM jobs_document WHERE kind=? ORDER BY id", row, kind.name());
    }
    public Entry save(Kind kind, String id, String owner, long expectedRevision, String payload) {
        if (expectedRevision < 0) throw JobsException.invalid("修订不能为负数");
        var now = Instant.now();
        if (expectedRevision == 0) {
            try {
                jdbc.update("INSERT INTO jobs_document(kind,id,owner_id,revision,payload,updated_at) VALUES(?,?,?,1,?,?)",
                        kind.name(), id, owner, payload, Timestamp.from(now));
            } catch (DuplicateKeyException e) { throw JobsException.conflict(); }
        } else if (jdbc.update("UPDATE jobs_document SET payload=?,revision=revision+1,updated_at=? WHERE kind=? AND id=? AND owner_id=? AND revision=?",
                payload, Timestamp.from(now), kind.name(), id, owner, expectedRevision) != 1) throw JobsException.conflict();
        return new Entry(id, owner, expectedRevision + 1, payload, now);
    }
    public void delete(Kind kind, String id, long expectedRevision) {
        if (jdbc.update("DELETE FROM jobs_document WHERE kind=? AND id=? AND revision=?", kind.name(), id, expectedRevision) != 1)
            throw JobsException.conflict();
    }
    public void deleteOwner(String owner) {
        jdbc.update("DELETE FROM jobs_document WHERE kind IN ('JD','SNAPSHOT','MATCH') AND owner_id=?", owner);
    }
    public String mode() { return "MYSQL"; }
}
