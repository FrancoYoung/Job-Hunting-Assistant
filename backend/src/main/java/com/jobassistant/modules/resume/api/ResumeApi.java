package com.jobassistant.modules.resume.api;

/** Owner D. Consumers depend on this interface, never internal services. */
public interface ResumeApi {
    ResumeSnapshot getSnapshot(String resumeId, String versionId);
    /** Read D's durable publication receipt under the current authenticated owner. */
    default ProposalAdoption getProposalAdoption(String resumeId, String taskId) {
        throw new com.jobassistant.shared.error.ModuleNotReadyException("resume adoption");
    }
    record ProposalAdoption(String status, String resumeId, String versionId, int versionNumber,
                            String label, java.time.Instant savedAt, boolean currentVersion) { }
}
