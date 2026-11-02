package com.jobassistant.modules.jobs.api;

/** Owner C. Consumers depend on this interface, never internal services. */
public interface JobsApi {
    JobTarget getTarget(String targetId);
    default JobTargetDetails getTargetDetails(String targetId) {
        return new JobTargetDetails(getTarget(targetId), "", "", "", "", null);
    }
}
