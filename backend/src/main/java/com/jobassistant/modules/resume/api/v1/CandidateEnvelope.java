package com.jobassistant.modules.resume.api.v1;

import java.time.Instant;
import java.util.List;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** Proposed D/E server-to-server contract. Never accept this envelope as a browser approval. */
public record CandidateEnvelope(String taskId, String ownerUserId, String resumeId,
        String baseVersionId, String baseRevision, ResumeDocument candidateDocument,
        InputBasis basis, String contentSha256, ValidationEvidence validation,
        Status status, List<String> conflicts, Instant expiresAt) {
    public CandidateEnvelope {
        taskId = id(taskId, "taskId"); ownerUserId = id(ownerUserId, "ownerUserId");
        resumeId = id(resumeId, "resumeId"); baseVersionId = id(baseVersionId, "baseVersionId");
        baseRevision = id(baseRevision, "baseRevision"); required(candidateDocument, "candidateDocument");
        required(basis, "basis"); basis.validateReferences(candidateDocument);
        contentSha256 = hash(contentSha256, "contentSha256");
        if (!contentSha256.equals(ContractDigests.sha256(candidateDocument))) {
            throw new IllegalArgumentException("Candidate content digest does not match document");
        }
        required(validation, "validation"); required(status, "status"); required(expiresAt, "expiresAt");
        conflicts = list(conflicts, "conflicts", 0, 100);
        conflicts.forEach(v -> text(v, "conflict", 1000));
        if (!contentSha256.equals(validation.contentSha256())
                || !ContractDigests.sha256(basis.profile()).equals(validation.profileSha256())
                || !ContractDigests.sha256(basis.target()).equals(validation.targetSha256())) {
            throw new IllegalArgumentException("Validation is not bound to this content and input basis");
        }
        if (!expiresAt.isAfter(validation.checkedAt())) throw new IllegalArgumentException("Invalid validation validity interval");
        if ((status == Status.READY || status == Status.CONFIRMED)
                && (validation.result() != ValidationResult.PASSED || !conflicts.isEmpty())) {
            throw new IllegalArgumentException("Ready candidates require explicit passed validation and no conflicts");
        }
        if ((status == Status.READY || status == Status.CONFIRMED) && candidateDocument.sections().stream().flatMap(s -> s.entries().stream())
                .flatMap(e -> e.bullets().stream()).anyMatch(b -> b.verification() != ResumeDocument.Verification.CONFIRMED || b.factIds().isEmpty())) {
            throw new IllegalArgumentException("Ready AI candidates cannot include unverified manual facts");
        }
    }

    public enum Status { READY, BLOCKED, ABANDONED, EXPIRED, CONFIRMED }
    public enum ValidationResult { PASSED, REJECTED, UNAVAILABLE }
    public record ValidationEvidence(ValidationResult result, String contentSha256, String profileSha256,
            String targetSha256, String validatorVersion, Instant checkedAt) {
        public ValidationEvidence {
            required(result, "validation result"); contentSha256 = hash(contentSha256, "validation contentSha256");
            profileSha256 = hash(profileSha256, "profileSha256"); targetSha256 = hash(targetSha256, "targetSha256");
            validatorVersion = id(validatorVersion, "validatorVersion"); required(checkedAt, "checkedAt");
        }
    }

    /** Browser submits only taskId; owner, baseline and validated content come from trusted storage. */
    public record ConfirmRequest(String taskId) {
        public ConfirmRequest { taskId = id(taskId, "taskId"); }
    }
    public record SaveReceipt(String taskId, String resumeId, String versionId, String revision,
            String contentSha256, Instant savedAt) {
        public SaveReceipt {
            taskId = id(taskId, "taskId"); resumeId = id(resumeId, "resumeId");
            versionId = id(versionId, "versionId"); revision = id(revision, "revision");
            contentSha256 = hash(contentSha256, "contentSha256"); required(savedAt, "savedAt");
        }
    }
}
