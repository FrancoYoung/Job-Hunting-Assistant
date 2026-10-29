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
public class ResumeExportRepository {
    public record ExportRow(String id, String owner, String resumeId, String versionId, String revision,
            String scope, String candidateTaskId, String inputHash, String snapshotJson, String status,
            String errorCode, String pdfSha256, String workerToken, Instant createdAt, Instant updatedAt) { }
    private static final String COLUMNS = "export_id,owner_user_id,resume_id,version_id,revision_id,scope,candidate_task_id,input_hash,snapshot_json,status,error_code,pdf_sha256,worker_token,created_at,updated_at";
    private final JdbcTemplate jdbc;
    private Connection coordinator;
    private String lockName;
    private final RowMapper<ExportRow> mapper = (r,n) -> new ExportRow(r.getString("export_id"),r.getString("owner_user_id"),
        r.getString("resume_id"),r.getString("version_id"),r.getString("revision_id"),r.getString("scope"),
        r.getString("candidate_task_id"),r.getString("input_hash"),r.getString("snapshot_json"),r.getString("status"),
        r.getString("error_code"),r.getString("pdf_sha256"),r.getString("worker_token"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    public ResumeExportRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public synchronized boolean acquireCoordinator() {
        try {
            if (coordinator != null) return ownsCoordinator();
            coordinator = Objects.requireNonNull(jdbc.getDataSource()).getConnection();
            lockName = "resume-pdf:" + coordinator.getCatalog();
            try (var s = coordinator.prepareStatement("SELECT GET_LOCK(?,0)")) {
                s.setString(1,lockName);
                try (var r=s.executeQuery()) { r.next(); if (r.getInt(1)==1) return true; }
            }
        } catch (Exception unavailable) { /* fail closed, no raw JDBC diagnostics in API */ }
        releaseCoordinator(); return false;
    }
    public synchronized boolean ownsCoordinator() {
        if (coordinator == null) return false;
        try (var s=coordinator.prepareStatement("SELECT IS_USED_LOCK(?)=CONNECTION_ID()")) {
            s.setString(1,lockName);
            try (var r=s.executeQuery()) { return r.next() && r.getBoolean(1); }
        } catch (Exception unavailable) { return false; }
    }
    public synchronized void releaseCoordinator() {
        if (coordinator == null) return;
        try (var s=coordinator.prepareStatement("SELECT RELEASE_LOCK(?)")) { s.setString(1,lockName); s.execute(); }
        catch (Exception ignored) { }
        try { coordinator.close(); } catch (Exception ignored) { }
        coordinator=null;
    }
    public void recoverInterrupted(Instant time) {
        if (!ownsCoordinator()) throw new IllegalStateException("No export coordinator");
        jdbc.update("UPDATE resume_export SET status='FAILED',error_code='WORKER_INTERRUPTED',updated_at=? WHERE status IN ('QUEUED','RUNNING')",Timestamp.from(time));
    }
    public Optional<ExportRow> find(String id, boolean lock) {
        if (lock) requireTransaction();
        return jdbc.query("SELECT "+COLUMNS+" FROM resume_export WHERE export_id=?"+(lock?" FOR UPDATE":""),mapper,id).stream().findFirst();
    }
    public Optional<ExportRow> cached(String owner,String resume,String hash) {
        requireTransaction();
        return jdbc.query("SELECT "+COLUMNS+" FROM resume_export WHERE owner_user_id=? AND resume_id=? AND input_hash=? AND status IN ('QUEUED','RUNNING','SUCCEEDED') ORDER BY created_at DESC LIMIT 1 FOR UPDATE",mapper,owner,resume,hash).stream().findFirst();
    }
    public List<ExportRow> list(String resume,String version,String revision) {
        return jdbc.query("SELECT "+COLUMNS+" FROM resume_export WHERE resume_id=? AND version_id=? AND revision_id=? AND scope='SAVED' ORDER BY created_at DESC,export_id DESC LIMIT 20",mapper,resume,version,revision);
    }
    public void insert(ExportRow r) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_export("+COLUMNS+") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",r.id(),r.owner(),r.resumeId(),r.versionId(),r.revision(),r.scope(),r.candidateTaskId(),r.inputHash(),r.snapshotJson(),r.status(),r.errorCode(),r.pdfSha256(),r.workerToken(),Timestamp.from(r.createdAt()),Timestamp.from(r.updatedAt()));
    }
    public void running(String id,String token,Instant time) {
        requireTransaction();
        if(jdbc.update("UPDATE resume_export SET status='RUNNING',updated_at=? WHERE export_id=? AND worker_token=? AND status='QUEUED'",Timestamp.from(time),id,token)!=1)
            throw new IllegalStateException("Export no longer queued");
    }
    public void finish(String id,String token,byte[] bytes,String sha,String error,Instant time) {
        requireTransaction();
        jdbc.update("UPDATE resume_export SET status=?,error_code=?,pdf_bytes=?,pdf_sha256=?,updated_at=? WHERE export_id=? AND worker_token=? AND status IN ('QUEUED','RUNNING')",
            error==null?"SUCCEEDED":"FAILED",error,bytes,sha,Timestamp.from(time),id,token);
    }
    public byte[] bytes(String id) {
        return jdbc.queryForObject("SELECT pdf_bytes FROM resume_export WHERE export_id=? AND status='SUCCEEDED'",byte[].class,id);
    }
    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Export writes require transaction");
    }
}
