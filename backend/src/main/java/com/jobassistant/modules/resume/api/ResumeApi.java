package com.jobassistant.modules.resume.api;

/** Owner D. Consumers depend on this interface, never internal services. */
public interface ResumeApi {
    ResumeSnapshot getSnapshot(String resumeId, String versionId);
    /** Reads the snapshot referenced by this owned document's current version pointer. */
    ResumeSnapshot getCurrentSnapshot(String resumeId);
    /** Optional version-bound contact context; photos are deliberately excluded from text AI requests. */
    default ResumeModels.Contact getContact(String resumeId, String versionId) { return null; }
    /** Rebind unchanged content to a user-authorized answer revision, preserving the old version. */
    default ResumeSnapshot refreshAnswerFacts(ResumeSnapshot expected, String profileRevision, String requestId) {
        throw new com.jobassistant.shared.error.ModuleNotReadyException("resume answer context");
    }
    /** Read D's durable publication receipt under the current authenticated owner. */
    default ProposalAdoption getProposalAdoption(String resumeId, String taskId) {
        throw new com.jobassistant.shared.error.ModuleNotReadyException("resume adoption");
    }
    record ProposalAdoption(String status, String resumeId, String versionId, int versionNumber,
                            String label, java.time.Instant savedAt, boolean currentVersion,
                            java.util.List<String> selectedSectionIds) {
        public ProposalAdoption(String status, String resumeId, String versionId, int versionNumber,
                                String label, java.time.Instant savedAt, boolean currentVersion) {
            this(status, resumeId, versionId, versionNumber, label, savedAt, currentVersion, null);
        }
    }
}
