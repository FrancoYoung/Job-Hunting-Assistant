package com.jobassistant.modules.jobs.api;

/** Called by A's administrator deletion orchestration. Never mutate C tables directly. */
public interface JobsDataLifecycleApi {
    void deleteUserData(String userId);
}
