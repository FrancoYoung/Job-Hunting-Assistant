package com.jobassistant.modules.profile.api;

/** Owner B. Consumers depend on this interface, never internal services. */
public interface ProfileApi {
    ProfileSnapshot getConfirmedSnapshot(String userId);
    ProfileSnapshot getSnapshotAt(String userId, long revision);
    ProfileDocument.Preferences getConfirmedPreferences(String userId);
    ConfirmedProfile getConfirmedDetails(String userId);
    ConfirmedProfile getConfirmedDetailsAt(String userId, long revision);
    default ProfileAnswerSync.Result supplementAnswers(String userId, String profileId, long expectedRevision,
                                                       java.util.List<ProfileAnswerSync.Answer> answers) {
        throw new com.jobassistant.shared.error.ModuleNotReadyException("profile answer synchronization");
    }
}
