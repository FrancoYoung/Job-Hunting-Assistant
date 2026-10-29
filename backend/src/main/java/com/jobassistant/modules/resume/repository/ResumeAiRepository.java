package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.AiCollaborationModels.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository @Profile("mysql")
public class ResumeAiRepository {
    public record RequestRow(String taskId,String owner,String resumeId,String kind,String contextJson,String instruction,String state,String changesJson,String reportJson,String errorCode,Instant createdAt,Instant updatedAt){ }
    public record OutboxRow(String eventId,String taskId,String owner,String resumeId,String receiptJson,String state,int attempts,String errorCode,Instant createdAt,Instant updatedAt){ }
    private final JdbcTemplate jdbc;
    public ResumeAiRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private final RowMapper<RequestRow> requests=(r,n)->new RequestRow(r.getString("task_id"),r.getString("owner_user_id"),r.getString("resume_id"),r.getString("kind"),r.getString("context_json"),r.getString("instruction"),r.getString("state"),r.getString("changes_json"),r.getString("report_json"),r.getString("error_code"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    private final RowMapper<OutboxRow> events=(r,n)->new OutboxRow(r.getString("event_id"),r.getString("task_id"),r.getString("owner_user_id"),r.getString("resume_id"),r.getString("receipt_json"),r.getString("state"),r.getInt("attempts"),r.getString("error_code"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    public Optional<RequestRow> request(String task,boolean lock){if(lock)transaction();return jdbc.query("SELECT * FROM resume_ai_request WHERE task_id=?"+(lock?" FOR UPDATE":""),requests,task).stream().findFirst();}
    public void insert(RequestRow r){transaction();jdbc.update("INSERT INTO resume_ai_request VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",r.taskId(),r.owner(),r.resumeId(),r.kind(),r.contextJson(),r.instruction(),r.state(),r.changesJson(),r.reportJson(),r.errorCode(),Timestamp.from(r.createdAt()),Timestamp.from(r.updatedAt()));}
    public void update(String task,String state,String changes,String report,String error,Instant now){transaction();jdbc.update("UPDATE resume_ai_request SET state=?,changes_json=?,report_json=?,error_code=?,updated_at=? WHERE task_id=?",state,changes,report,error,Timestamp.from(now),task);}
    public void enqueue(String owner,CandidateEnvelope.SaveReceipt receipt){transaction();String event="saved:"+ContractDigests.sha256(receipt.taskId());
        jdbc.update("INSERT INTO resume_ai_outbox VALUES(?,?,?,?,?,'PENDING',0,NULL,?,?)",event,receipt.taskId(),owner,receipt.resumeId(),ContractJson.write(receipt),Timestamp.from(receipt.savedAt()),Timestamp.from(receipt.savedAt()));}
    public Optional<OutboxRow> event(String task,boolean lock){if(lock)transaction();return jdbc.query("SELECT * FROM resume_ai_outbox WHERE task_id=?"+(lock?" FOR UPDATE":""),events,task).stream().findFirst();}
    /** Scan immutable keys, so a frozen owner's unmodifiable row cannot monopolize every batch. */
    public List<OutboxRow> pendingAfter(String eventId){
        if(eventId==null)return jdbc.query("SELECT * FROM resume_ai_outbox WHERE state='PENDING' ORDER BY event_id LIMIT 20",events);
        return jdbc.query("SELECT * FROM resume_ai_outbox WHERE state='PENDING' AND event_id>? ORDER BY event_id LIMIT 20",events,eventId);
    }
    public void attempt(String task,Instant now){transaction();jdbc.update("UPDATE resume_ai_outbox SET attempts=attempts+1,error_code=NULL,updated_at=? WHERE task_id=? AND state='PENDING'",Timestamp.from(now),task);}
    public void delivered(String task,String error,Instant now){transaction();jdbc.update("UPDATE resume_ai_outbox SET state=?,error_code=?,updated_at=? WHERE task_id=? AND state='PENDING'",error==null?"SENT":"PENDING",error,Timestamp.from(now),task);}
    private static void transaction(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("AI write requires transaction");}
}
