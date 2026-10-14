package com.jobassistant.modules.account.continuation.repository;

import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.account.continuation.domain.ContinuationRecords.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Short transactions are controlled by the service. External participant calls never occur here. */
@Repository
@Profile({"mysql", "account-test"})
public class JdbcContinuationRepository {
    private final JdbcClient jdbc;
    private static final RowMapper<Intent> INTENT = (r, n) -> new Intent(r.getString("id"), r.getString("source_kind"),
        r.getString("source_guest_id"), r.getString("user_id"), r.getString("route_name"), r.getString("action_name"),
        r.getString("draft_id"), r.getString("draft_revision"), r.getString("target_id"), r.getString("target_revision"),
        r.getString("target_display_name"), r.getLong("context_version"), r.getString("transfer_id"), time(r, "expires_at"), time(r, "created_at"));
    private static final RowMapper<Transfer> TRANSFER = (r, n) -> new Transfer(r.getString("id"), r.getString("source_guest_id"),
        r.getString("target_user_id"), r.getString("draft_id"), r.getString("draft_revision"), r.getString("state"),
        r.getString("inspection_id"), r.getString("inspection_state"), r.getString("source_revision"), r.getString("target_revision"),
        time(r, "inspection_expires_at"), r.getString("conflict_sections"), r.getInt("conflict_count"), r.getString("resolution_token"),
        r.getString("profile_id"), r.getString("profile_revision"), r.getInt("attempts"), r.getString("lease_token"), time(r, "lease_until"), r.getString("error_code"));
    private static final RowMapper<Target> TARGET = (r, n) -> new Target(r.getString("intent_id"), r.getLong("context_version"),
        r.getString("state"), r.getString("result_target_id"), r.getString("result_revision"), r.getString("result_display_name"),
        r.getInt("attempts"), r.getString("lease_token"), time(r, "lease_until"), r.getString("error_code"));
    public JdbcContinuationRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
    private static Instant time(ResultSet r, String name) throws SQLException { Timestamp t = r.getTimestamp(name); return t == null ? null : t.toInstant(); }
    private static Timestamp time(Instant instant) { return instant == null ? null : Timestamp.from(instant); }

    public Optional<Intent> intent(String id, boolean lock) {
        return jdbc.sql("SELECT * FROM account_flow_intent WHERE id = :id" + (lock ? " FOR UPDATE" : ""))
            .param("id", id).query(INTENT).optional();
    }
    public void insertIntent(Intent i) {
        jdbc.sql("""
            INSERT INTO account_flow_intent (id,source_kind,source_guest_id,user_id,route_name,action_name,
              draft_id,draft_revision,target_id,target_revision,target_display_name,context_version,transfer_id,expires_at,created_at)
            VALUES (:id,:kind,:guest,:user,:route,:action,:draft,:draftRev,:target,:targetRev,:display,1,NULL,:expires,:created)
            """).param("id", i.intentId()).param("kind", i.sourceKind()).param("guest", i.guestId()).param("user", i.userId())
            .param("route", i.routeName()).param("action", i.action()).param("draft", i.draftId()).param("draftRev", i.draftRevision())
            .param("target", i.targetId()).param("targetRev", i.targetRevision()).param("display", i.targetDisplayName())
            .param("expires", time(i.expiresAt())).param("created", time(i.createdAt())).update();
        insertTarget(i.intentId(), 1);
    }
    public void claimIntent(String id, String userId, String transferId) {
        jdbc.sql("UPDATE account_flow_intent SET user_id=:user,transfer_id=:transfer WHERE id=:id")
            .param("user", userId).param("transfer", transferId).param("id", id).update();
    }
    public Optional<Transfer> transfer(String id, boolean lock) {
        return jdbc.sql("SELECT * FROM account_transfer_job WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
            .param("id", id).query(TRANSFER).optional();
    }
    public Optional<Transfer> transferByGuest(String guestId) {
        return jdbc.sql("SELECT * FROM account_transfer_job WHERE source_guest_id=:id")
            .param("id", guestId).query(TRANSFER).optional();
    }
    public void insertTransfer(String id, String guestId, String userId, String draftId, String revision) {
        jdbc.sql("""
            INSERT INTO account_transfer_job (id,source_guest_id,target_user_id,draft_id,draft_revision,state)
            VALUES (:id,:guest,:user,:draft,:revision,'PENDING')
            """).param("id", id).param("guest", guestId).param("user", userId).param("draft", draftId).param("revision", revision).update();
    }
    public boolean beginTransfer(String id, String state, String token, Instant until, Instant now, String resolutionToken) {
        return jdbc.sql("""
            UPDATE account_transfer_job SET state=:state,lease_token=:token,lease_until=:until,
                attempts=attempts+1,error_code=NULL,resolution_token=:resolution,
                inspection_id=CASE WHEN :state='CHECKING' THEN NULL ELSE inspection_id END,
                inspection_state=CASE WHEN :state='CHECKING' THEN NULL ELSE inspection_state END,
                source_revision=CASE WHEN :state='CHECKING' THEN NULL ELSE source_revision END,
                target_revision=CASE WHEN :state='CHECKING' THEN NULL ELSE target_revision END,
                inspection_expires_at=CASE WHEN :state='CHECKING' THEN NULL ELSE inspection_expires_at END,
                conflict_sections=CASE WHEN :state='CHECKING' THEN NULL ELSE conflict_sections END,
                conflict_count=CASE WHEN :state='CHECKING' THEN 0 ELSE conflict_count END
            WHERE id=:id AND state NOT IN ('COMPLETED','CANCELLED') AND (lease_until IS NULL OR lease_until<=:now)
            """).param("state", state).param("token", token).param("until", time(until)).param("id", id)
            .param("resolution", resolutionToken).param("now", time(now)).update() == 1;
    }
    public boolean inspected(String id, String token, ProfileInspection result, String sections, Instant now) {
        String state = result.state() == InspectionState.READY ? "READY" : "NEEDS_RESOLUTION";
        return jdbc.sql("""
            UPDATE account_transfer_job SET state=:state,inspection_id=:inspection,inspection_state=:inspectionState,
                source_revision=:sourceRev,target_revision=:targetRev,inspection_expires_at=:expires,
                conflict_sections=:sections,conflict_count=:count,resolution_token=NULL,lease_token=NULL,lease_until=NULL
            WHERE id=:id AND state='CHECKING' AND lease_token=:token AND lease_until>:now
            """).param("state", state).param("inspection", result.inspectionId()).param("inspectionState", result.state().name())
            .param("sourceRev", result.sourceRevision()).param("targetRev", result.targetRevision()).param("expires", time(result.expiresAt()))
            .param("sections", sections).param("count", result.conflictSummary() == null ? 0 : result.conflictSummary().itemCount())
            .param("id", id).param("token", token).param("now", time(now)).update() == 1;
    }
    public boolean applied(String id, String token, ProfileApplyResult result, Instant now) {
        return jdbc.sql("""
            UPDATE account_transfer_job SET state=:state,profile_id=:profile,profile_revision=:revision,error_code=:error,
                lease_token=NULL,lease_until=NULL,resolution_token=CASE WHEN :state='COMPLETED' THEN NULL ELSE resolution_token END
            WHERE id=:id AND state='RUNNING' AND lease_token=:token AND lease_until>:now
            """).param("state", result.state().name()).param("profile", result.profile() == null ? null : result.profile().profileId())
            .param("revision", result.profile() == null ? null : result.profile().revision()).param("error", result.errorCode())
            .param("id", id).param("token", token).param("now", time(now)).update() == 1;
    }
    public void transferFailure(String id, String token, String code) {
        jdbc.sql("""
            UPDATE account_transfer_job SET state='RETRY_REQUIRED',error_code=:code,lease_token=NULL,lease_until=NULL
            WHERE id=:id AND lease_token=:token AND state NOT IN ('COMPLETED','CANCELLED')
            """).param("id", id).param("token", token).param("code", code).update();
    }
    public void blockTransfer(String id) {
        jdbc.sql("""
            UPDATE account_transfer_job SET state='BLOCKED_DEPENDENCY',error_code='DEPENDENCY_NOT_READY',lease_token=NULL,lease_until=NULL
            WHERE id=:id AND state NOT IN ('COMPLETED','CANCELLED')
            """).param("id", id).update();
    }
    public Optional<Target> target(String intentId, long version) {
        return jdbc.sql("SELECT * FROM account_target_continuation WHERE intent_id=:id AND context_version=:version")
            .param("id", intentId).param("version", version).query(TARGET).optional();
    }
    private void insertTarget(String id, long version) {
        jdbc.sql("INSERT INTO account_target_continuation (intent_id,context_version,state) VALUES (:id,:version,'PENDING')")
            .param("id", id).param("version", version).update();
    }
    public boolean beginTarget(String id, long version, String token, Instant until, Instant now) {
        return jdbc.sql("""
            UPDATE account_target_continuation SET state='RUNNING',attempts=attempts+1,lease_token=:token,lease_until=:until,error_code=NULL
            WHERE intent_id=:id AND context_version=:version AND state NOT IN ('READY','CANCELLED')
                AND (lease_until IS NULL OR lease_until<=:now)
            """).param("id", id).param("version", version).param("token", token).param("until", time(until)).param("now", time(now)).update() == 1;
    }
    public boolean targetFinished(String id, long version, String token, TargetContinuationResult result, Instant now) {
        return jdbc.sql("""
            UPDATE account_target_continuation SET state=:state,result_target_id=:target,result_revision=:revision,
                result_display_name=:display,error_code=:error,lease_token=NULL,lease_until=NULL
            WHERE intent_id=:id AND context_version=:version AND lease_token=:token AND lease_until>:now
                AND state='RUNNING' AND EXISTS (SELECT 1 FROM account_flow_intent i WHERE i.id=:id AND i.context_version=:version)
            """).param("state", result.state().name()).param("target", result.target() == null ? null : result.target().targetId())
            .param("revision", result.target() == null ? null : result.target().revision())
            .param("display", result.target() == null ? null : result.target().displayName()).param("error", result.errorCode())
            .param("id", id).param("version", version).param("token", token).param("now", time(now)).update() == 1;
    }
    public void targetFailure(String id, long version, String token, String code) {
        jdbc.sql("""
            UPDATE account_target_continuation SET state='RETRY_REQUIRED',error_code=:code,lease_token=NULL,lease_until=NULL
            WHERE intent_id=:id AND context_version=:version AND lease_token=:token AND state='RUNNING'
            """).param("id", id).param("version", version).param("token", token).param("code", code).update();
    }
    public void blockTarget(String id, long version) {
        jdbc.sql("""
            UPDATE account_target_continuation SET state='BLOCKED_DEPENDENCY',error_code='DEPENDENCY_NOT_READY',lease_token=NULL,lease_until=NULL
            WHERE intent_id=:id AND context_version=:version AND state NOT IN ('READY','CANCELLED')
            """).param("id", id).param("version", version).update();
    }
    public void updateTarget(String id, long expectedVersion, TargetReference target) {
        int changed = jdbc.sql("""
            UPDATE account_flow_intent SET target_id=:target,target_revision=:revision,target_display_name=:display,
                context_version=context_version+1 WHERE id=:id AND context_version=:version
            """).param("target", target.targetId()).param("revision", target.revision()).param("display", target.displayName())
            .param("id", id).param("version", expectedVersion).update();
        if (changed != 1) throw new IllegalStateException("Intent changed after lock");
        jdbc.sql("""
            UPDATE account_target_continuation SET state='CANCELLED',lease_token=NULL,lease_until=NULL
            WHERE intent_id=:id AND context_version=:version
            """).param("id", id).param("version", expectedVersion).update();
        insertTarget(id, expectedVersion + 1);
    }
    public void cleanupUser(String userId) {
        String owned = "SELECT id FROM account_flow_intent WHERE user_id=:user OR (user_id IS NULL AND source_guest_id IN "
            + "(SELECT id FROM account_guest WHERE bound_user_id=:user))";
        jdbc.sql("DELETE FROM account_target_continuation WHERE intent_id IN (" + owned + ")").param("user", userId).update();
        jdbc.sql("DELETE FROM account_flow_intent WHERE user_id=:user OR (user_id IS NULL AND source_guest_id IN (SELECT id FROM account_guest WHERE bound_user_id=:user))")
            .param("user", userId).update();
        jdbc.sql("DELETE FROM account_transfer_job WHERE target_user_id=:user").param("user", userId).update();
    }
}
