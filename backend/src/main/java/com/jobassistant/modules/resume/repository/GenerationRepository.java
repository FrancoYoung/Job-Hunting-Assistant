package com.jobassistant.modules.resume.repository;

import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
@Profile("mysql")
public class GenerationRepository {
    public record Row(String taskId,String owner,String resumeId,String targetId,String basisJson,String validationJson,
            String status,String errorCode,String versionId,String revision,String exportId,String token,Instant createdAt,Instant updatedAt) { }
    private final JdbcTemplate jdbc;
    private Connection coordinator;
    private String lockName;
    private final RowMapper<Row> mapper=(r,n)->new Row(r.getString("task_id"),r.getString("owner_user_id"),r.getString("resume_id"),
        r.getString("target_id"),r.getString("basis_json"),r.getString("validation_json"),r.getString("status"),r.getString("error_code"),
        r.getString("version_id"),r.getString("revision_id"),r.getString("export_id"),r.getString("worker_token"),
        r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    public GenerationRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public synchronized boolean acquireCoordinator(){
        try {
            if(coordinator!=null)return ownsCoordinator();
            coordinator=Objects.requireNonNull(jdbc.getDataSource()).getConnection();
            lockName="resume-generation:"+coordinator.getCatalog();
            try(var s=coordinator.prepareStatement("SELECT GET_LOCK(?,0)")){
                s.setString(1,lockName);try(var r=s.executeQuery()){if(r.next()&&r.getInt(1)==1)return true;}
            }
        }catch(Exception unavailable){ }
        releaseCoordinator();return false;
    }
    public synchronized boolean ownsCoordinator(){
        if(coordinator==null)return false;
        try(var s=coordinator.prepareStatement("SELECT IS_USED_LOCK(?)=CONNECTION_ID()")){
            s.setString(1,lockName);try(var r=s.executeQuery()){return r.next()&&r.getBoolean(1);}
        }catch(Exception unavailable){return false;}
    }
    public synchronized void releaseCoordinator(){
        if(coordinator==null)return;
        try(var s=coordinator.prepareStatement("SELECT RELEASE_LOCK(?)")){s.setString(1,lockName);s.execute();}catch(Exception ignored){ }
        try{coordinator.close();}catch(Exception ignored){ }coordinator=null;
    }
    public void recoverInterrupted(Instant time){
        if(!ownsCoordinator())throw new IllegalStateException("No generation coordinator");
        jdbc.update("UPDATE resume_generation SET status='FAILED',error_code='WORKER_INTERRUPTED',updated_at=? WHERE status IN ('QUEUED','GENERATING','VALIDATING')",Timestamp.from(time));
        jdbc.update("UPDATE resume_generation SET status='SAVED_PDF_FAILED',error_code='WORKER_INTERRUPTED',updated_at=? WHERE status='PDF_PENDING' AND export_id IS NULL",Timestamp.from(time));
    }
    public Optional<Row> find(String task,boolean lock){
        if(lock)requireTransaction();
        return jdbc.query("SELECT * FROM resume_generation WHERE task_id=?"+(lock?" FOR UPDATE":""),mapper,task).stream().findFirst();
    }
    /** The caller holds the owning document lock, serializing requests for this draft. */
    public boolean hasActive(String resumeId){
        requireTransaction();
        return !jdbc.queryForList("SELECT task_id FROM resume_generation WHERE resume_id=? AND status IN ('QUEUED','GENERATING','VALIDATING','PDF_PENDING') LIMIT 1 FOR UPDATE",String.class,resumeId).isEmpty();
    }
    public void insert(Row r){
        requireTransaction();
        jdbc.update("INSERT INTO resume_generation(task_id,owner_user_id,resume_id,target_id,basis_json,validation_json,status,error_code,version_id,revision_id,export_id,worker_token,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            r.taskId(),r.owner(),r.resumeId(),r.targetId(),r.basisJson(),r.validationJson(),r.status(),r.errorCode(),r.versionId(),r.revision(),r.exportId(),r.token(),Timestamp.from(r.createdAt()),Timestamp.from(r.updatedAt()));
    }
    public void update(Row r){
        requireTransaction();
        if(jdbc.update("UPDATE resume_generation SET validation_json=?,status=?,error_code=?,version_id=?,revision_id=?,export_id=?,updated_at=? WHERE task_id=? AND owner_user_id=? AND worker_token=?",
            r.validationJson(),r.status(),r.errorCode(),r.versionId(),r.revision(),r.exportId(),Timestamp.from(r.updatedAt()),r.taskId(),r.owner(),r.token())!=1)throw new IllegalStateException("Generation disappeared");
    }
    private static void requireTransaction(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Generation writes require transaction");}
}
