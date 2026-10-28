package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ProfileDocument;

@Service
public class PreferenceService {
    private final ProfileService profiles;
    public PreferenceService(ProfileService profiles) { this.profiles = profiles; }
    public ProfileDocument.Preferences readConfirmed(String userId) {
        return profiles.getConfirmedPreferences(userId);
    }
    public ProfileDocument save(ProfileDocument.Preferences preferences, long expectedRevision) {
        var current = profiles.read();
        return profiles.save(new ProfileDocument(current.profileId(), current.revision(), current.basics(), current.experiences(), preferences, current.migrationKeys()), expectedRevision);
    }
}
