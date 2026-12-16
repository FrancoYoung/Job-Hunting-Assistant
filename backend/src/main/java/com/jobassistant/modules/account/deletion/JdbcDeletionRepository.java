package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.orchestration.DeletionPhase;
import com.jobassistant.modules.account.domain.AccountUser;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@Repository
@Profile({"mysql", "account-test"})
public class JdbcDeletionRepository implements DeletionRepository {
    private final JdbcClient jdbc;
    public JdbcDeletionRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
    private static Instant time(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name); return value == null ? null : value.toInstant();
    }
    private static Timestamp time(Instant value) { return value == null ? null : Timestamp.from(value); }
    private static final RowMapper<AccountUser> ACCOUNT = (rs, n) -> new AccountUser(rs.getString("id"),
        rs.getString("username"), rs.getString("username_normalized"), rs.getString("password_hash"), rs.getString("role"),
        rs.getString("status"), rs.getLong("auth_version"), rs.getLong("row_version"), time(rs,"created_at"), time(rs,"updated_at"));
    private static final RowMapper<Job> JOB = (rs, n) -> new Job(rs.getString("id"), rs.getString("target_user_id"),
        rs.getString("requested_by"), rs.getString("state"), time(rs,"created_at"), time(rs,"completed_at"),
        rs.getString("claim_token"), time(rs,"lease_until"), rs.getLong("row_version"), rs.getInt("automatic_attempts"),
        rs.getString("error_code"), rs.getBoolean("retry_allowed"), time(rs,"next_retry_at"));
    private static final RowMapper<Step> STEP = (rs, n) -> new Step(rs.getString("job_id"), rs.getString("module"),
        DeletionPhase.valueOf(rs.getString("phase")), rs.getString("state"), rs.getInt("attempt_count"),
        rs.getInt("automatic_attempts"), rs.getString("claim_token"), time(rs,"lease_until"), rs.getLong("row_version"),
        rs.getString("error_code"), rs.getBoolean("retry_allowed"), time(rs,"next_retry_at"));
    @Override public void requireAvailable() { }
    @Override public Optional<AccountUser> account(String id, boolean lock) {
        return jdbc.sql("SELECT * FROM account_user WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
            .param("id", id).query(ACCOUNT).optional();
    }
    @Override public Optional<Job> job(String id, boolean lock) {
        return jdbc.sql("SELECT * FROM account_deletion_job WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
            .param("id", id).query(JOB).optional();
    }
    @Override public Optional<Job> jobForTarget(String id) {
        return jdbc.sql("SELECT * FROM account_deletion_job WHERE target_user_id=:id").param("id",id).query(JOB).optional();
    }
    @Override public List<Job> jobs(long offset, int size) {
        return jdbc.sql("SELECT * FROM account_deletion_job ORDER BY created_at DESC, id LIMIT :size OFFSET :offset")
            .param("size",size).param("offset",offset).query(JOB).list();
    }
    @Override public long countJobs() { return jdbc.sql("SELECT COUNT(*) FROM account_deletion_job").query(Long.class).single(); }
    @Override public List<Step> steps(String id) {
        return jdbc.sql("SELECT * FROM account_deletion_step WHERE job_id=:id ORDER BY CASE phase WHEN 'PREPARE' THEN 0 ELSE 1 END, module")
            .param("id",id).query(STEP).list();
    }
    @Override public List<Step> lockedSteps(String id) {
        return jdbc.sql("SELECT * FROM account_deletion_step WHERE job_id=:id ORDER BY module,phase FOR UPDATE")
            .param("id",id).query(STEP).list();
    }
    @Override public List<String> boundGuestIds(String id) {
        // Keep historical/expired bindings in the closure; their private drafts may still exist in a data module.
        return jdbc.sql("SELECT id FROM account_guest WHERE bound_user_id=:id ORDER BY id")
            .param("id",id).query(String.class).list();
    }
    @Override public List<String> candidates(Instant now, int limit) {
        return jdbc.sql("""
            SELECT j.id FROM account_deletion_job j WHERE j.state <> 'COMPLETED' AND (
              EXISTS (SELECT 1 FROM account_deletion_step s WHERE s.job_id=j.id
                AND (s.phase='PREPARE' OR NOT EXISTS (SELECT 1 FROM account_deletion_step p
                    WHERE p.job_id=j.id AND p.phase='PREPARE' AND p.state <> 'COMPLETED'))
                AND (s.state='PENDING' OR (s.state='RUNNING' AND s.lease_until <= :now)
                  OR (s.state IN ('IN_PROGRESS','RETRY_REQUIRED','BLOCKED_DEPENDENCY') AND s.retry_allowed=TRUE
                    AND s.automatic_attempts < :maximum AND s.next_retry_at <= :now)))
              OR (NOT EXISTS (SELECT 1 FROM account_deletion_step s WHERE s.job_id=j.id AND s.state <> 'COMPLETED')
                AND ((j.claim_token IS NOT NULL AND j.lease_until <= :now)
                  OR (j.claim_token IS NULL AND j.automatic_attempts < :maximum
                    AND (j.next_retry_at IS NULL OR j.next_retry_at <= :now))))
            ) ORDER BY j.created_at,j.id LIMIT 20
            """).param("now",time(now)).param("maximum",limit).query(String.class).list();
    }
    @Override public void create(String id, String target, String actor, Instant now) {
        jdbc.sql("""
            INSERT INTO account_deletion_job (id,target_user_id,requested_by,state,created_at,row_version,automatic_attempts,retry_allowed)
            VALUES (:id,:target,:actor,'PENDING',:now,1,0,FALSE)
            """).param("id",id).param("target",target).param("actor",actor).param("now",time(now)).update();
        for (String module : List.of("profile","jobs","resume","aitools")) {
            for (String phase : List.of("PREPARE","CLEANUP")) {
                jdbc.sql("""
                    INSERT INTO account_deletion_step (job_id,module,phase,state,attempt_count,automatic_attempts,row_version,retry_allowed)
                    VALUES (:id,:module,:phase,'PENDING',0,0,1,FALSE)
                    """).param("id",id).param("module",module).param("phase",phase).update();
            }
        }
        audit(actor,id,target,"SUBMITTED",now);
    }
    @Override public int markDeleting(String id, long version, Instant now) {
        return jdbc.sql("""
            UPDATE account_user SET status='DELETING',auth_version=auth_version+1,row_version=row_version+1,updated_at=:now
             WHERE id=:id AND row_version=:version AND role='STUDENT' AND status IN ('ACTIVE','DISABLED')
            """).param("id",id).param("version",version).param("now",time(now)).update();
    }
    @Override public void claimStep(Step s, String token, Instant expiry) {
        int changed = jdbc.sql("""
            UPDATE account_deletion_step SET state='RUNNING',attempt_count=attempt_count+1,automatic_attempts=automatic_attempts+1,
                claim_token=:token,lease_until=:expiry,row_version=row_version+1,error_code=NULL,next_retry_at=NULL,retry_allowed=FALSE
             WHERE job_id=:job AND module=:module AND phase=:phase AND row_version=:version
            """).param("token",token).param("expiry",time(expiry)).param("job",s.jobId()).param("module",s.module())
            .param("phase",s.phase().name()).param("version",s.rowVersion()).update();
        if (changed != 1) throw new IllegalStateException("Deletion claim changed");
    }
    @Override public void finishStep(Claim c, String state, String error, boolean retry, Instant next) {
        int changed = jdbc.sql("""
            UPDATE account_deletion_step SET state=:state,error_code=:error,retry_allowed=:retry,next_retry_at=:next,
                claim_token=NULL,lease_until=NULL,row_version=row_version+1
             WHERE job_id=:job AND module=:module AND phase=:phase AND state='RUNNING' AND claim_token=:token AND row_version=:version
            """).param("state",state).param("error",error).param("retry",retry).param("next",time(next))
            .param("job",c.jobId()).param("module",c.module()).param("phase",c.phase().name())
            .param("token",c.claimToken()).param("version",c.rowVersion()).update();
        if (changed != 1) throw new IllegalStateException("Deletion result changed");
    }
    @Override public void exhaustStep(Step s) {
        jdbc.sql("""
            UPDATE account_deletion_step SET state='RETRY_REQUIRED',error_code='WORKER_INTERRUPTED',retry_allowed=TRUE,
                next_retry_at=NULL,claim_token=NULL,lease_until=NULL,row_version=row_version+1
             WHERE job_id=:job AND module=:module AND phase=:phase AND row_version=:version
            """).param("job",s.jobId()).param("module",s.module()).param("phase",s.phase().name()).param("version",s.rowVersion()).update();
    }
    @Override public void claimFinalizer(Job j, String token, Instant expiry) {
        int changed = jdbc.sql("""
            UPDATE account_deletion_job SET state='FINALIZING',claim_token=:token,lease_until=:expiry,row_version=row_version+1,
                automatic_attempts=automatic_attempts+1,error_code=NULL,retry_allowed=FALSE,next_retry_at=NULL
             WHERE id=:id AND row_version=:version
            """).param("token",token).param("expiry",time(expiry)).param("id",j.id()).param("version",j.rowVersion()).update();
        if (changed != 1) throw new IllegalStateException("Deletion finalization claim changed");
    }
    @Override public void changeJobState(String id, String state, String error, boolean retry, Instant next, boolean release) {
        jdbc.sql("UPDATE account_deletion_job SET state=:state,error_code=:error,retry_allowed=:retry,next_retry_at=:next,"
            + "row_version=row_version+1" + (release ? ",claim_token=NULL,lease_until=NULL" : "") + " WHERE id=:id")
            .param("state",state).param("error",error).param("retry",retry).param("next",time(next)).param("id",id).update();
    }
    @Override public void retryFailed(String id, Instant now) {
        jdbc.sql("""
            UPDATE account_deletion_step SET state='PENDING',automatic_attempts=0,error_code=NULL,next_retry_at=:now,
                claim_token=NULL,lease_until=NULL,row_version=row_version+1,retry_allowed=FALSE
             WHERE job_id=:id AND state IN ('RETRY_REQUIRED','BLOCKED_DEPENDENCY') AND retry_allowed=TRUE
            """).param("id",id).param("now",time(now)).update();
        jdbc.sql("""
            UPDATE account_deletion_job SET state='PENDING',automatic_attempts=0,error_code=NULL,next_retry_at=:now,
                claim_token=NULL,lease_until=NULL,row_version=row_version+1,retry_allowed=FALSE WHERE id=:id
            """).param("id",id).param("now",time(now)).update();
    }
    @Override public void eraseGuestBindings(String id) {
        jdbc.sql("DELETE FROM account_guest WHERE bound_user_id=:id").param("id",id).update();
    }
    @Override public void eraseAccountIdentity(String id, Instant now) {
        int changed = jdbc.sql("""
            UPDATE account_user SET username=NULL,username_normalized=NULL,password_hash=NULL,avatar_png=NULL,status='DELETED',
                auth_version=auth_version+1,row_version=row_version+1,updated_at=:now WHERE id=:id AND role='STUDENT' AND status='DELETING'
            """).param("id",id).param("now",time(now)).update();
        if (changed != 1) throw new IllegalStateException("Account deletion finalization changed");
        jdbc.sql("DELETE FROM account_job_application WHERE owner_id = :id").param("id", id).update();
    }
    @Override public void complete(Job j, String actor, Instant now) {
        jdbc.sql("""
            UPDATE account_deletion_job SET state='COMPLETED',completed_at=:now,claim_token=NULL,lease_until=NULL,
                error_code=NULL,next_retry_at=NULL,retry_allowed=FALSE,row_version=row_version+1 WHERE id=:id
            """).param("id",j.id()).param("now",time(now)).update();
        audit(actor,j.id(),j.targetUserId(),"COMPLETED",now);
    }
    private void audit(String actor,String job,String target,String action,Instant now) {
        jdbc.sql("""
            INSERT INTO account_deletion_audit (id,actor_id,job_id,target_user_id,action,occurred_at)
            VALUES (:id,:actor,:job,:target,:action,:now)
            """).param("id",UUID.randomUUID().toString()).param("actor",actor).param("job",job)
            .param("target",target).param("action",action).param("now",time(now)).update();
    }
}
