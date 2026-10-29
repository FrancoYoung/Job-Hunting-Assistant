package com.jobassistant.modules.resume.api.v1;

/** Proposed mapping for later HTTP integration; P1 adds no business endpoint or exception handler. */
public enum ResumeContractError {
    INVALID_CONTENT(400), UNAUTHENTICATED(401), RESOURCE_NOT_FOUND(404),
    REVISION_CONFLICT(409), CANDIDATE_STATE_CONFLICT(409), CANDIDATE_EXPIRED(409),
    VALIDATION_BINDING_MISMATCH(409), FACT_VALIDATION_REJECTED(422),
    DEPENDENCY_NOT_READY(503), VALIDATION_UNAVAILABLE(503), VALIDATION_TIMEOUT(504);

    private final int proposedHttpStatus;
    ResumeContractError(int status) { this.proposedHttpStatus = status; }
    public int proposedHttpStatus() { return proposedHttpStatus; }
}
