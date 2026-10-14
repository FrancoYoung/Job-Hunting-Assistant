package com.jobassistant.modules.account.api.orchestration;

/** Metadata only. Completion means async work is quiescent or reliably isolated, never just cancelled. */
public record DeletionParticipantResult(State state, String errorCode, boolean retryAllowed) {
    public enum State { COMPLETED, IN_PROGRESS, RETRY_REQUIRED, BLOCKED_DEPENDENCY }
    public DeletionParticipantResult {
        if (state == null) throw new IllegalArgumentException("Deletion result state is required");
        if (errorCode != null && !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) errorCode = "PARTICIPANT_FAILED";
        if (state == State.COMPLETED) { errorCode = null; retryAllowed = false; }
    }
    public static DeletionParticipantResult completed() { return new DeletionParticipantResult(State.COMPLETED, null, false); }
}
