package com.jobassistant.modules.resume.api;

/** Background confirmation under an authenticated user; E supplies an explicitly authorized proposal. */
public interface ResumePublicationApi {
    void confirmAutomatic(String resumeId, String taskId);
}
