package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.ProfileDocument;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/** Only B-owned storage. Account IDs and guest IDs stay in separate namespaces. */
@Repository @Profile("mysql")
public class JdbcProfileContinuationRepository {
    public record Guest(String guestId,String draftId,long revision,ProfileDocument document,Instant expiresAt,String boundUserId,boolean fenced) {}
    public record Receipt(String hash,String guestId,String draftId,long revision,Instant expiresAt,String userId,String transferId) {}
    public record Transfer(String id,String guestId,String draftId,long sourceRevision,String userId,String origin,String inspectionId,boolean completed,ProfileDocument result) {}
    public record Inspection(String id,String transferId,long sourceRevision,String targetProfileId,long targetRevision,String state,Instant expiresAt,String resolutionHash,String strategy,String affectedSections,int itemCount,long targetGeneration) {}
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    public JdbcProfileContinuationRepository(JdbcTemplate jdbc,JsonMapper json) { this.jdbc=jdbc; this.json=json; }
    private ProfileDocument document(String payload) { return payload==null?null:json.readValue(payload,ProfileDocument.class); }
    private Instant instant(Timestamp timestamp) { return timestamp==null?null:timestamp.toInstant(); }
    private final RowMapper<Guest> guestMapper=(r,n)->new Guest(r.getString("guest_id"),r.getString("draft_id"),r.getLong("revision"),document(r.getString("payload")),instant(r.getTimestamp("expires_at")),r.getString("bound_user_id"),r.getBoolean("fenced"));
    private final RowMapper<Receipt> receiptMapper=(r,n)->new Receipt(r.getString("receipt_hash"),r.getString("guest_id"),r.getString("draft_id"),r.getLong("source_revision"),instant(r.getTimestamp("expires_at")),r.getString("claimed_user_id"),r.getString("transfer_id"));
    private final RowMapper<Transfer> transferMapper=(r,n)->new Transfer(r.getString("transfer_id"),r.getString("guest_id"),r.getString("draft_id"),r.getLong("source_revision"),r.getString("target_user_id"),r.getString("origin"),r.getString("inspection_id"),r.getBoolean("completed"),document(r.getString("result_payload")));
    private final RowMapper<Inspection> inspectionMapper=(r,n)->new Inspection(r.getString("inspection_id"),r.getString("transfer_id"),r.getLong("source_revision"),r.getString("target_profile_id"),r.getLong("target_revision"),r.getString("inspection_state"),instant(r.getTimestamp("expires_at")),r.getString("resolution_hash"),r.getString("strategy"),r.getString("affected_sections"),r.getInt("item_count"),r.getLong("target_generation"));
    public Optional<Guest> guest(String id,boolean lock) { return jdbc.query("SELECT * FROM profile_guest_draft WHERE guest_id=?"+(lock?" FOR UPDATE":""),guestMapper,id).stream().findFirst(); }
    public Optional<Guest> guestByDraft(String id) { return jdbc.query("SELECT * FROM profile_guest_draft WHERE draft_id=?",guestMapper,id).stream().findFirst(); }
    public void ensureGuest(String guestId,ProfileDocument empty,Instant expiry) {
        jdbc.update("INSERT INTO profile_guest_draft (guest_id,draft_id,revision,payload,expires_at,fenced) VALUES (?,?,0,?,?,FALSE) ON DUPLICATE KEY UPDATE guest_id=guest_id",guestId,empty.profileId(),json.writeValueAsString(empty),Timestamp.from(expiry));
    }
    public boolean saveGuest(String guestId,long expected,ProfileDocument document) {
        int changed=jdbc.update("UPDATE profile_guest_draft SET revision=?,payload=? WHERE guest_id=? AND revision=? AND fenced=FALSE AND bound_user_id IS NULL",document.revision(),json.writeValueAsString(document),guestId,expected);
        if(changed==1) jdbc.update("INSERT INTO profile_guest_draft_history (guest_id,draft_id,revision,payload) VALUES (?,?,?,?)",guestId,document.profileId(),document.revision(),json.writeValueAsString(document));
        return changed==1;
    }
    public void bind(String guestId,String userId) { jdbc.update("UPDATE profile_guest_draft SET bound_user_id=? WHERE guest_id=?",userId,guestId); }
    public void insertReceipt(Receipt receipt) { jdbc.update("INSERT INTO profile_login_receipt (receipt_hash,guest_id,draft_id,source_revision,expires_at) VALUES (?,?,?,?,?)",receipt.hash(),receipt.guestId(),receipt.draftId(),receipt.revision(),Timestamp.from(receipt.expiresAt())); }
    public Optional<Receipt> receipt(String hash,boolean lock) { return jdbc.query("SELECT * FROM profile_login_receipt WHERE receipt_hash=?"+(lock?" FOR UPDATE":""),receiptMapper,hash).stream().findFirst(); }
    public void claimReceipt(String hash,String user,String transfer) { jdbc.update("UPDATE profile_login_receipt SET claimed_user_id=?,transfer_id=? WHERE receipt_hash=?",user,transfer,hash); }
    public Optional<Transfer> transfer(String id,boolean lock) { return jdbc.query("SELECT * FROM profile_continuation_transfer WHERE transfer_id=?"+(lock?" FOR UPDATE":""),transferMapper,id).stream().findFirst(); }
    public Optional<Transfer> transferForGuest(String guestId) { return jdbc.query("SELECT * FROM profile_continuation_transfer WHERE guest_id=?",transferMapper,guestId).stream().findFirst(); }
    public void insertTransfer(Transfer transfer) { jdbc.update("INSERT INTO profile_continuation_transfer (transfer_id,guest_id,draft_id,source_revision,target_user_id,origin,completed) VALUES (?,?,?,?,?,?,FALSE)",transfer.id(),transfer.guestId(),transfer.draftId(),transfer.sourceRevision(),transfer.userId(),transfer.origin()); }
    public Optional<Inspection> inspection(String id) { if(id==null) return Optional.empty(); return jdbc.query("SELECT * FROM profile_continuation_inspection WHERE inspection_id=?",inspectionMapper,id).stream().findFirst(); }
    public void insertInspection(Inspection inspection) {
        jdbc.update("INSERT INTO profile_continuation_inspection (inspection_id,transfer_id,source_revision,target_profile_id,target_revision,inspection_state,expires_at,strategy,affected_sections,item_count,target_generation) VALUES (?,?,?,?,?,?,?,?,?,?,?)",inspection.id(),inspection.transferId(),inspection.sourceRevision(),inspection.targetProfileId(),inspection.targetRevision(),inspection.state(),Timestamp.from(inspection.expiresAt()),inspection.strategy(),inspection.affectedSections(),inspection.itemCount(),inspection.targetGeneration());
        jdbc.update("UPDATE profile_continuation_transfer SET inspection_id=? WHERE transfer_id=?",inspection.id(),inspection.transferId());
    }
    public void resolution(String inspectionId,String hash,String strategy) { jdbc.update("UPDATE profile_continuation_inspection SET resolution_hash=?,strategy=? WHERE inspection_id=?",hash,strategy,inspectionId); }
    public void completed(String transferId,ProfileDocument result) { jdbc.update("UPDATE profile_continuation_transfer SET completed=TRUE,result_payload=? WHERE transfer_id=?",json.writeValueAsString(result),transferId); }
    public List<Transfer> transfers(String user) { return jdbc.query("SELECT * FROM profile_continuation_transfer WHERE target_user_id=? ORDER BY transfer_id",transferMapper,user); }
    public List<String> guestIds(String user) { return jdbc.query("SELECT guest_id FROM profile_guest_draft WHERE bound_user_id=?",(r,n)->r.getString(1),user); }
    public void fence(String guestId) { jdbc.update("INSERT INTO profile_guest_draft (guest_id,revision,fenced) VALUES (?,0,TRUE) ON DUPLICATE KEY UPDATE fenced=TRUE",guestId); }
    public void eraseGuest(String guestId) {
        jdbc.update("DELETE FROM profile_guest_draft_history WHERE guest_id=?",guestId);
        jdbc.update("DELETE FROM profile_login_receipt WHERE guest_id=?",guestId);
        jdbc.update("UPDATE profile_guest_draft SET payload=NULL,draft_id=NULL,revision=0,expires_at=NULL,bound_user_id=NULL,fenced=TRUE WHERE guest_id=?",guestId);
    }
    public void deleteTransfers(String user) {
        for(var transfer:transfers(user)) jdbc.update("DELETE FROM profile_continuation_inspection WHERE transfer_id=?",transfer.id());
        jdbc.update("DELETE FROM profile_continuation_transfer WHERE target_user_id=?",user);
    }
}
