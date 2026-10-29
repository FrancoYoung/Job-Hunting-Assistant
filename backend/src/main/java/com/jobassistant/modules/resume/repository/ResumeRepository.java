package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.domain.ResumeRows.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.IncorrectUpdateSemanticsDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * D-only SQL. Writes and explicit locks require the caller's transaction, after A's write guard.
 * There is no in-memory production fallback and no access to another module's tables.
 */
@Repository
@Profile("mysql")
public class ResumeRepository {
    private final JdbcTemplate jdbc;

    private final RowMapper<DocumentRow> documents = (rs, n) -> new DocumentRow(
            rs.getString("resume_id"), rs.getString("owner_user_id"), rs.getString("title"),
            rs.getString("state"), rs.getString("current_version_id"), rs.getString("current_revision_id"),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    private final RowMapper<VersionRow> versions = (rs, n) -> new VersionRow(
            rs.getString("version_id"), rs.getString("resume_id"), rs.getString("origin"),
            rs.getString("source_version_id"), rs.getString("head_revision_id"), rs.getTimestamp("created_at").toInstant());
    private final RowMapper<RevisionRow> revisions = (rs, n) -> new RevisionRow(
            rs.getString("revision_id"), rs.getString("version_id"), rs.getString("document_json"),
            rs.getString("basis_json"), rs.getString("content_hash"), rs.getTimestamp("created_at").toInstant());
    private final RowMapper<OperationRow> operations = (rs, n) -> new OperationRow(
            rs.getString("owner_user_id"), rs.getString("operation_id"), rs.getString("kind"),
            rs.getString("request_hash"), rs.getString("receipt_json"), rs.getTimestamp("created_at").toInstant());
    private final RowMapper<TaskRow> tasks = (rs, n) -> new TaskRow(
            rs.getString("task_id"), rs.getString("owner_user_id"), rs.getString("resume_id"),
            rs.getString("kind"), rs.getString("base_version_id"), rs.getString("base_revision_id"),
            rs.getString("state"), rs.getString("payload_json"), rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    public ResumeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<DocumentRow> findDocument(String id) {
        return jdbc.query("SELECT * FROM resume_document WHERE resume_id=?", documents, id).stream().findFirst();
    }

    public Optional<DocumentRow> lockDocument(String id) {
        requireTransaction();
        return jdbc.query("SELECT * FROM resume_document WHERE resume_id=? FOR UPDATE", documents, id).stream().findFirst();
    }

    public List<DocumentRow> listDocuments(String owner) {
        return jdbc.query("SELECT * FROM resume_document WHERE owner_user_id=? AND state='ACTIVE' ORDER BY updated_at DESC,resume_id",
                documents, owner);
    }

    public void insertDocument(DocumentRow row) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_document(resume_id,owner_user_id,title,state,current_version_id,current_revision_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)",
                row.id(), row.owner(), row.title(), row.state(), row.currentVersion(), row.currentRevision(),
                timestamp(row.createdAt()), timestamp(row.updatedAt()));
    }

    public void updateDocument(DocumentRow row) {
        requireTransaction();
        exactlyOne(jdbc.update("UPDATE resume_document SET title=?,state=?,current_version_id=?,current_revision_id=?,updated_at=? WHERE resume_id=? AND owner_user_id=? AND state='ACTIVE'",
                row.title(), row.state(), row.currentVersion(), row.currentRevision(), timestamp(row.updatedAt()), row.id(), row.owner()));
    }

    public Optional<VersionRow> findVersion(String id) {
        return jdbc.query("SELECT * FROM resume_version WHERE version_id=?" + currentRead(), versions, id).stream().findFirst();
    }

    public List<VersionRow> listVersions(String resumeId) {
        return jdbc.query("SELECT * FROM resume_version WHERE resume_id=? ORDER BY created_at DESC,version_id", versions, resumeId);
    }

    public void insertVersion(VersionRow row) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_version(version_id,resume_id,origin,source_version_id,head_revision_id,created_at) VALUES(?,?,?,?,?,?)",
                row.id(), row.resumeId(), row.origin(), row.sourceVersion(), row.headRevision(), timestamp(row.createdAt()));
    }

    public void updateVersionHead(String versionId, String revisionId) {
        requireTransaction();
        // Keep even internal misuse from pointing a version at another version's revision.
        exactlyOne(jdbc.update("UPDATE resume_version SET head_revision_id=? WHERE version_id=? AND EXISTS (SELECT 1 FROM resume_revision WHERE revision_id=? AND version_id=?)",
                revisionId, versionId, revisionId, versionId));
    }

    public Optional<RevisionRow> findRevision(String id) {
        return jdbc.query("SELECT * FROM resume_revision WHERE revision_id=?" + currentRead(), revisions, id).stream().findFirst();
    }

    public void insertRevision(RevisionRow row) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_revision(revision_id,version_id,document_json,basis_json,content_hash,created_at) VALUES(?,?,?,?,?,?)",
                row.id(), row.versionId(), row.documentJson(), row.basisJson(), row.contentHash(), timestamp(row.createdAt()));
    }

    public Optional<OperationRow> findOperation(String owner, String id) {
        return jdbc.query("SELECT * FROM resume_operation WHERE owner_user_id=? AND operation_id=?" + currentRead(), operations, owner, id).stream().findFirst();
    }

    public void insertOperation(OperationRow row) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_operation(owner_user_id,operation_id,kind,request_hash,receipt_json,created_at) VALUES(?,?,?,?,?,?)",
                row.owner(), row.id(), row.kind(), row.requestHash(), row.receiptJson(), timestamp(row.createdAt()));
    }

    public Optional<TaskRow> findTask(String id) {
        return jdbc.query("SELECT * FROM resume_task WHERE task_id=?", tasks, id).stream().findFirst();
    }

    public Optional<TaskRow> lockTask(String id) {
        requireTransaction();
        return jdbc.query("SELECT * FROM resume_task WHERE task_id=? FOR UPDATE", tasks, id).stream().findFirst();
    }

    public List<TaskRow> listTasks(String resumeId) {
        return jdbc.query("SELECT * FROM resume_task WHERE resume_id=? ORDER BY created_at,task_id", tasks, resumeId);
    }

    public void insertTask(TaskRow row) {
        requireTransaction();
        jdbc.update("INSERT INTO resume_task(task_id,owner_user_id,resume_id,kind,base_version_id,base_revision_id,state,payload_json,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
                row.id(), row.owner(), row.resumeId(), row.kind(), row.baseVersion(), row.baseRevision(), row.state(),
                row.payloadJson(), timestamp(row.createdAt()), timestamp(row.updatedAt()));
    }

    public void updateTask(TaskRow row) {
        requireTransaction();
        // Identity, owner, target and baseline are immutable after the task has been registered.
        exactlyOne(jdbc.update("UPDATE resume_task SET state=?,payload_json=?,updated_at=? WHERE task_id=? AND owner_user_id=? AND resume_id=? AND kind=?",
                row.state(), row.payloadJson(), timestamp(row.updatedAt()), row.id(), row.owner(), row.resumeId(), row.kind()));
    }

    /** Removes body/basis/candidate data, retaining only a document tombstone and minimal operation receipts. */
    public void deleteResumeContent(String resumeId, Instant now) {
        requireTransaction();
        jdbc.update("DELETE FROM resume_ai_outbox WHERE resume_id=?", resumeId);
        jdbc.update("DELETE FROM resume_ai_request WHERE resume_id=?", resumeId);
        jdbc.update("DELETE FROM resume_photo_snapshot WHERE resume_id=?", resumeId);
        jdbc.update("DELETE FROM resume_generation WHERE resume_id=?", resumeId);
        jdbc.update("DELETE FROM resume_export WHERE resume_id=?", resumeId);
        jdbc.update("UPDATE resume_task SET state='CANCELLED',payload_json=NULL,updated_at=? WHERE resume_id=?", timestamp(now), resumeId);
        jdbc.update("UPDATE resume_document SET title='',state='DELETED',current_version_id=NULL,current_revision_id=NULL,updated_at=? WHERE resume_id=?",
                timestamp(now), resumeId);
        jdbc.update("DELETE FROM resume_revision WHERE version_id IN (SELECT version_id FROM resume_version WHERE resume_id=?)", resumeId);
        jdbc.update("DELETE FROM resume_version WHERE resume_id=?", resumeId);
    }

    /** A has already frozen this owner. Isolate late tasks before its CLEANUP phase removes private content. */
    public void prepareOwnerDeletion(String owner, Instant now) {
        requireTransaction();
        jdbc.update("DELETE FROM resume_ai_outbox WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_ai_request WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_photo_snapshot WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_generation WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_export WHERE owner_user_id=?", owner);
        jdbc.update("UPDATE resume_document SET title='',state='DELETED',current_version_id=NULL,current_revision_id=NULL,updated_at=? WHERE owner_user_id=?",
                timestamp(now), owner);
        jdbc.update("UPDATE resume_task SET state='CANCELLED',payload_json=NULL,updated_at=? WHERE owner_user_id=?", timestamp(now), owner);
    }

    public void deleteOwner(String owner) {
        requireTransaction();
        jdbc.update("DELETE FROM resume_ai_outbox WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_ai_request WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_photo_snapshot WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_generation WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_export WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_task WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_operation WHERE owner_user_id=?", owner);
        jdbc.update("DELETE FROM resume_revision WHERE version_id IN (SELECT v.version_id FROM resume_version v JOIN resume_document d ON d.resume_id=v.resume_id WHERE d.owner_user_id=?)", owner);
        jdbc.update("DELETE FROM resume_version WHERE resume_id IN (SELECT resume_id FROM resume_document WHERE owner_user_id=?)", owner);
        jdbc.update("DELETE FROM resume_document WHERE owner_user_id=?", owner);
    }

    /** Count every D row, including cancelled tasks, revisions and tombstones, not merely visible resumes. */
    public long countOwnerData(String owner) {
        Long count = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM resume_document WHERE owner_user_id=?) + (SELECT COUNT(*) FROM resume_version v JOIN resume_document d ON d.resume_id=v.resume_id WHERE d.owner_user_id=?) + (SELECT COUNT(*) FROM resume_revision r JOIN resume_version v ON v.version_id=r.version_id JOIN resume_document d ON d.resume_id=v.resume_id WHERE d.owner_user_id=?) + (SELECT COUNT(*) FROM resume_operation WHERE owner_user_id=?) + (SELECT COUNT(*) FROM resume_task WHERE owner_user_id=?)",
                Long.class, owner, owner, owner, owner, owner);
        Long exports = jdbc.queryForObject("SELECT COUNT(*) FROM resume_export WHERE owner_user_id=?", Long.class, owner);
        Long generations = jdbc.queryForObject("SELECT COUNT(*) FROM resume_generation WHERE owner_user_id=?", Long.class, owner);
        Long collaboration = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM resume_ai_request WHERE owner_user_id=?) + (SELECT COUNT(*) FROM resume_ai_outbox WHERE owner_user_id=?) + (SELECT COUNT(*) FROM resume_photo_snapshot WHERE owner_user_id=?)", Long.class, owner, owner, owner);
        return (count == null ? 0 : count) + (exports == null ? 0 : exports) + (generations == null ? 0 : generations) + (collaboration == null ? 0 : collaboration);
    }

    public void deleteCandidateExports(String taskId) {
        requireTransaction();
        jdbc.update("DELETE FROM resume_export WHERE candidate_task_id=? AND scope='CANDIDATE'", taskId);
    }

    private static Timestamp timestamp(Instant value) { return Timestamp.from(value); }

    private static String currentRead() {
        // A caller may already have established a REPEATABLE READ snapshot before entering
        // the service. A write must see a committed receipt/revision after acquiring A's lock,
        // rather than mixing fresh locked document pointers with an older consistent read.
        return TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? " FOR UPDATE" : "";
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Resume writes and row locks require an active transaction");
        }
    }

    private static void exactlyOne(int changed) {
        if (changed != 1) throw new IncorrectUpdateSemanticsDataAccessException("Resume row no longer exists or has inconsistent ownership");
    }
}
