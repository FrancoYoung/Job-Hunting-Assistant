package com.jobassistant.modules.profile.api;

/** Legacy self-clear API for an ACTIVE current user. A's account deletion must use its signed AccountDeletionParticipant SPI. */
public interface ProfileCleanupApi {
    void cleanupForAccountDeletion(String userId);
}
