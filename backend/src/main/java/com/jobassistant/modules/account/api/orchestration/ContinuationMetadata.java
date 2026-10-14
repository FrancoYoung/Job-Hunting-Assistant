package com.jobassistant.modules.account.api.orchestration;

import java.time.Instant;
import java.util.List;

/** A-owned integration metadata. No questionnaire, fact body, photo, or resume content belongs here. */
public final class ContinuationMetadata {
    private ContinuationMetadata() { }
    public record DraftReference(String draftId, String revision) { }
    public record TargetReference(String targetId, String revision, String displayName) { }
    public record ProfileReference(String profileId, String revision) { }
    public enum InspectionState { READY, CONFLICT, STALE }
    public enum ProfileApplyState { COMPLETED, RUNNING, RETRY_REQUIRED }
    public enum TargetResultState { READY, NEEDS_TARGET_SELECTION, RETRY_REQUIRED }
    public record ConflictSummary(List<String> affectedSections, int itemCount) { }
    public record ProfileTransferContext(String transferId, String sourceGuestId, String targetUserId, DraftReference source) { }
    public record ProfileInspection(String inspectionId, InspectionState state, String sourceRevision,
        String targetRevision, Instant expiresAt, ConflictSummary conflictSummary) { }
    public record ProfileApplyContext(ProfileTransferContext transfer, String inspectionId, String sourceRevision,
        String targetRevision, String resolutionToken) {
        @Override public String toString() { return "ProfileApplyContext[transferId=" + transfer.transferId() + ", redacted]"; }
    }
    public record ProfileApplyResult(ProfileApplyState state, ProfileReference profile, String errorCode) { }
    public record TargetContinuationContext(String operationId, String intentId, long contextVersion,
        String sourceGuestId, String targetUserId, TargetReference target) { }
    public record TargetContinuationResult(TargetResultState state, TargetReference target, String errorCode) { }
}
