package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.service.ResumeException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
@Profile("mysql")
public class MysqlResumeStore implements ResumeStore {
    private final JdbcTemplate jdbc;
    private final RowMapper<Entry> row = (rs, n) -> new Entry(rs.getString("id"), rs.getString("owner_id"), rs.getLong("revision"), rs.getString("payload"), rs.getTimestamp("updated_at").toInstant());
    public MysqlResumeStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Optional<Entry> find(String id, String owner) { return jdbc.query("SELECT * FROM resume_document WHERE id=? AND owner_id=?", row, id, owner).stream().findFirst(); }
    public List<Entry> list(String owner) { return jdbc.query("SELECT * FROM resume_document WHERE owner_id=? ORDER BY updated_at DESC,id", row, owner); }
    public Entry save(String id, String owner, long expected, String payload) {
        var now = Instant.now();
        if (expected < 0) throw ResumeException.conflict();
        if (expected == 0) {
            try { jdbc.update("INSERT INTO resume_document(id,owner_id,revision,payload,updated_at) VALUES(?,?,1,?,?)", id, owner, payload, Timestamp.from(now)); }
            catch (DuplicateKeyException e) { throw ResumeException.conflict(); }
        } else if (jdbc.update("UPDATE resume_document SET payload=?,revision=revision+1,updated_at=? WHERE id=? AND owner_id=? AND revision=?", payload, Timestamp.from(now), id, owner, expected) != 1) throw ResumeException.conflict();
        return new Entry(id, owner, expected + 1, payload, now);
    }
    public boolean reserveConfirmation(String id, String taskId, String token, Instant now, Instant expiresAt) {
        try {
            jdbc.update("INSERT INTO resume_confirmation_lease(resume_id,task_id,claim_token,expires_at) VALUES(?,?,?,?)",
                id, taskId, token, Timestamp.from(expiresAt));
            return true;
        } catch (DuplicateKeyException occupied) {
            return jdbc.update("UPDATE resume_confirmation_lease SET claim_token=?,expires_at=? WHERE resume_id=? AND task_id=? AND expires_at<=?",
                token, Timestamp.from(expiresAt), id, taskId, Timestamp.from(now)) == 1;
        }
    }
    public void releaseConfirmation(String id, String taskId, String token) {
        jdbc.update("DELETE FROM resume_confirmation_lease WHERE resume_id=? AND task_id=? AND claim_token=?", id, taskId, token);
    }
    @org.springframework.transaction.annotation.Transactional
    public Entry saveConfirmed(String id, String owner, long revision, String payload, String taskId, String token, Instant now) {
        int claimed = jdbc.update("DELETE FROM resume_confirmation_lease WHERE resume_id=? AND task_id=? AND claim_token=? AND expires_at>?",
            id, taskId, token, Timestamp.from(now));
        if (claimed != 1) throw ResumeException.confirming();
        return save(id, owner, revision, payload);
    }
    public void delete(String id, String owner, long revision) {
        if (jdbc.update("DELETE FROM resume_document WHERE id=? AND owner_id=? AND revision=?", id, owner, revision) != 1) throw ResumeException.conflict();
    }
    public void deleteOwner(String owner) { jdbc.update("DELETE FROM resume_document WHERE owner_id=?", owner); }
    public String mode() { return "MYSQL"; }
}
