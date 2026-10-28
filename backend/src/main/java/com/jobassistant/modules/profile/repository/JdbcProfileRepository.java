package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.service.ProfileException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.util.Optional;

@Repository
@Profile("mysql")
public class JdbcProfileRepository implements ProfileRepository {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    public JdbcProfileRepository(JdbcTemplate jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }

    public Optional<ProfileDocument> find(String ownerId) {
        return jdbc.query("SELECT payload FROM profile_document WHERE owner_id = ?",
            (rs, row) -> json.readValue(rs.getString(1), ProfileDocument.class), ownerId).stream().findFirst();
    }
    public Optional<ProfileDocument> findRevision(String ownerId, long revision) {
        return jdbc.query("SELECT payload FROM profile_document_history WHERE owner_id = ? AND revision = ?",
            (rs, row) -> json.readValue(rs.getString(1), ProfileDocument.class), ownerId, revision).stream().findFirst();
    }
    public long generation(String ownerId) {
        return jdbc.query("SELECT generation FROM profile_target_epoch WHERE owner_id = ?", (rs, row) -> rs.getLong(1), ownerId).stream().findFirst().orElse(0L);
    }
    private void changed(String ownerId) {
        jdbc.update("INSERT INTO profile_target_epoch (owner_id, generation) VALUES (?, 1) ON DUPLICATE KEY UPDATE generation = generation + 1", ownerId);
    }

    @Transactional
    public ProfileDocument save(String ownerId, long expectedRevision, ProfileDocument document) {
        if (document.revision() != expectedRevision + 1) throw ProfileException.conflict();
        String payload = json.writeValueAsString(document);
        if (expectedRevision == 0) {
            try {
                jdbc.update("INSERT INTO profile_document (owner_id, profile_id, revision, payload) VALUES (?, ?, ?, ?)",
                    ownerId, document.profileId(), document.revision(), payload);
            } catch (DuplicateKeyException ex) { throw ProfileException.conflict(); }
        } else {
            int changed = jdbc.update("UPDATE profile_document SET revision = ?, payload = ? WHERE owner_id = ? AND profile_id = ? AND revision = ?",
                document.revision(), payload, ownerId, document.profileId(), expectedRevision);
            if (changed != 1) throw ProfileException.conflict();
        }
        jdbc.update("INSERT INTO profile_document_history (owner_id, revision, payload) VALUES (?, ?, ?)",
            ownerId, document.revision(), payload);
        changed(ownerId);
        return document;
    }

    @Transactional
    public void delete(String ownerId) {
        jdbc.update("DELETE FROM profile_document_history WHERE owner_id = ?", ownerId);
        jdbc.update("DELETE FROM profile_document WHERE owner_id = ?", ownerId);
        changed(ownerId);
    }
}
