package com.jobassistant.modules.resume.api;

/** Owner D. Consumers depend on this interface, never internal services. */
public interface ResumeApi {
    ResumeSnapshot getSnapshot(String resumeId, String versionId);
}
