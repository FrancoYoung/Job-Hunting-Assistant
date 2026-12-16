package com.jobassistant.modules.aitools.repository;

import com.jobassistant.modules.aitools.api.CopilotModels.AutoAdoption;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Repository
@Profile("mysql")
public class ResumeAdoptionQueue {
    public record Claim(String conversationId, String owner, String resumeId, String taskId, int attempts, String token) { }
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ResumeAdoptionQueue(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    /** Called in the same transaction that publishes the READY conversation. */
    public void enqueue(String id, String owner, String resumeId, String taskId) {
        jdbc.update("INSERT INTO aitools_resume_adoption(conversation_id,owner_id,resume_id,task_id,state,available_at) VALUES(?,?,?,?,'PENDING',?)",
            id, owner, resumeId, taskId, Timestamp.from(clock.instant()));
    }

    public AutoAdoption status(String id, String owner) {
        return jdbc.query("SELECT state,message FROM aitools_resume_adoption WHERE conversation_id=? AND owner_id=?",
            (rs, n) -> new AutoAdoption(rs.getString(1), rs.getString(2)), id, owner).stream().findFirst().orElse(null);
    }

    public Optional<Claim> claim() {
        var now = clock.instant();
        var due = Timestamp.from(now);
        var candidates = jdbc.query("""
            SELECT conversation_id,owner_id,resume_id,task_id,attempts FROM aitools_resume_adoption
            WHERE state IN ('PENDING','RUNNING') AND available_at<=?
            ORDER BY available_at,conversation_id LIMIT 8
            """, (rs, n) -> new Claim(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getInt(5) + 1, UUID.randomUUID().toString()), due);
        for (var claim : candidates) {
            int updated = jdbc.update("""
                UPDATE aitools_resume_adoption SET state='RUNNING', attempts=attempts+1, lease_token=?, available_at=?, message=NULL
                WHERE conversation_id=? AND state IN ('PENDING','RUNNING') AND available_at<=?
                """, claim.token(), Timestamp.from(now.plus(Duration.ofMinutes(5))), claim.conversationId(), due);
            if (updated == 1) return Optional.of(claim);
        }
        return Optional.empty();
    }

    public void finish(Claim claim, String state, String message) {
        var next = clock.instant();
        if ("PENDING".equals(state)) next = next.plusSeconds(1L << Math.min(claim.attempts(), 8));
        jdbc.update("""
            UPDATE aitools_resume_adoption SET state=?, message=?, available_at=?, lease_token=NULL
            WHERE conversation_id=? AND lease_token=? AND state='RUNNING'
            """, state, message, Timestamp.from(next), claim.conversationId(), claim.token());
    }

    public void deleteOwner(String owner) {
        jdbc.update("DELETE FROM aitools_resume_adoption WHERE owner_id=?", owner);
    }
}
