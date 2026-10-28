package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.util.Optional;

/** local remains database-free; guest drafts are persisted explicitly in the browser. */
@Repository
@Profile("!mysql")
public class UnavailableProfileRepository implements ProfileRepository {
    private ModuleNotReadyException unavailable() { return new ModuleNotReadyException("profile persistence (mysql required)"); }
    public Optional<ProfileDocument> find(String ownerId) { throw unavailable(); }
    public Optional<ProfileDocument> findRevision(String ownerId, long revision) { throw unavailable(); }
    public long generation(String ownerId) { throw unavailable(); }
    public ProfileDocument save(String ownerId, long expectedRevision, ProfileDocument document) { throw unavailable(); }
    public void delete(String ownerId) { throw unavailable(); }
}
