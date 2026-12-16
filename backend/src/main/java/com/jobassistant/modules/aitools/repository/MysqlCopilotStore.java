package com.jobassistant.modules.aitools.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;

@Repository
@Profile("mysql")
public class MysqlCopilotStore implements CopilotStore {
    private final JdbcTemplate jdbc;
    private final RowMapper<Entry> row = (r, n) -> new Entry(Kind.valueOf(r.getString("kind")), r.getString("id"),
        r.getString("owner_id"), r.getString("parent_id"), r.getString("task_id"), r.getString("request_id"),
        r.getLong("revision"), r.getString("payload"), r.getTimestamp("created_at").toInstant(), r.getTimestamp("expires_at").toInstant());
    public MysqlCopilotStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private <T> T execute(Supplier<T> action) {
        try { return action.get(); }
        catch (DuplicateKeyException e) { throw CopilotStore.conflict(); }
        catch (DataAccessException e) { throw CopilotStore.unavailable(); }
    }
    public Optional<Entry> find(Kind kind, String owner, String id) {
        return execute(() -> jdbc.query("SELECT * FROM aitools_document WHERE kind=? AND owner_id=? AND id=?", row, kind.name(), owner, id).stream().findFirst());
    }
    public List<Entry> list(Kind kind, String owner, String parentId) {
        return execute(() -> parentId == null
            ? jdbc.query("SELECT * FROM aitools_document WHERE kind=? AND owner_id=? ORDER BY created_at DESC,id", row, kind.name(), owner)
            : jdbc.query("SELECT * FROM aitools_document WHERE kind=? AND owner_id=? AND parent_id=? ORDER BY created_at DESC,id", row, kind.name(), owner, parentId));
    }
    public Optional<Entry> task(String owner, String taskId) {
        return execute(() -> jdbc.query("SELECT * FROM aitools_document WHERE kind='CONVERSATION' AND owner_id=? AND task_id=?", row, owner, taskId).stream().findFirst());
    }
    public Entry save(Entry e) {
        return execute(() -> {
            if (e.revision() == 0) {
                jdbc.update("INSERT INTO aitools_document(kind,id,owner_id,parent_id,task_id,request_id,revision,payload,created_at,expires_at) VALUES(?,?,?,?,?,?,1,?,?,?)",
                    e.kind().name(), e.id(), e.owner(), e.parentId(), e.taskId(), e.requestId(), e.payload(), Timestamp.from(e.createdAt()), Timestamp.from(e.expiresAt()));
            } else if (jdbc.update("UPDATE aitools_document SET task_id=?,payload=?,revision=revision+1 WHERE kind=? AND id=? AND owner_id=? AND revision=?",
                    e.taskId(), e.payload(), e.kind().name(), e.id(), e.owner(), e.revision()) != 1) throw CopilotStore.conflict();
            return new Entry(e.kind(), e.id(), e.owner(), e.parentId(), e.taskId(), e.requestId(), e.revision() + 1, e.payload(), e.createdAt(), e.expiresAt());
        });
    }
    public void deleteConversation(String owner, String id, long revision) {
        execute(() -> {
            if (jdbc.update("DELETE FROM aitools_document WHERE kind='CONVERSATION' AND owner_id=? AND id=? AND revision=?", owner, id, revision) != 1) throw CopilotStore.conflict();
            return null;
        });
    }
    public void deleteOwner(String owner) {
        execute(() -> jdbc.update("DELETE FROM aitools_document WHERE owner_id=?", owner));
    }
    public void purgeExpired(String owner, Instant now) {
        execute(() -> jdbc.update("DELETE FROM aitools_document WHERE owner_id=? AND expires_at<=?", owner, Timestamp.from(now)));
    }
    public boolean persistent() { return true; }
}
