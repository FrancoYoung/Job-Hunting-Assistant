package com.jobassistant.modules.account.api.orchestration;

/** Runs a persisted resume adoption task without an HTTP session. The owner must come from the queue. */
public interface BackgroundResumeAdoption {
    void confirm(String persistedUserId, String resumeId, String taskId);
}
