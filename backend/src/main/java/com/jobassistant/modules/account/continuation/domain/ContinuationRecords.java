package com.jobassistant.modules.account.continuation.domain;

import java.time.Instant;

/** Internal records never form an HTTP response: leases and opaque approval tokens must remain private. */
public final class ContinuationRecords {
    private ContinuationRecords() { }
    public record Intent(String intentId, String sourceKind, String guestId, String userId, String routeName, String action,
        String draftId, String draftRevision, String targetId, String targetRevision, String targetDisplayName,
        long contextVersion, String transferId, Instant expiresAt, Instant createdAt) { }
    public record Transfer(String transferId, String guestId, String userId, String draftId, String draftRevision,
        String state, String inspectionId, String inspectionState, String sourceRevision, String targetRevision,
        Instant inspectionExpiresAt, String conflictSections, int conflictCount, String resolutionToken,
        String profileId, String profileRevision, int attempts, String leaseToken, Instant leaseUntil, String errorCode) {
        @Override public String toString() { return "Transfer[transferId=" + transferId + ", state=" + state + ", redacted]"; }
    }
    public record Target(String intentId, long contextVersion, String state, String resultTargetId,
        String resultRevision, String resultDisplayName, int attempts, String leaseToken, Instant leaseUntil, String errorCode) {
        @Override public String toString() { return "Target[intentId=" + intentId + ", contextVersion=" + contextVersion + ", state=" + state + "]"; }
    }
}
