package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.ProfileDocument;
import java.util.Optional;

/** All writes compare revisions atomically and retain immutable history. */
public interface ProfileRepository {
    Optional<ProfileDocument> find(String ownerId);
    Optional<ProfileDocument> findRevision(String ownerId, long revision);
    /** Monotonic across self-clear/recreation, including transitions through an empty profile. */
    long generation(String ownerId);
    ProfileDocument save(String ownerId, long expectedRevision, ProfileDocument document);
    void delete(String ownerId);
}
