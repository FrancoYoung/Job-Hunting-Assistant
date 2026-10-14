package com.jobassistant.modules.account.continuation.web;

import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.ConflictSummary;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Safe HTTP views intentionally exclude source guest IDs, target account IDs, lease tokens and approval tokens. */
public final class ContinuationViews {
    private ContinuationViews() { }
    public record Capabilities(boolean profileReady, boolean targetReady, boolean ready) { }
    public record ReadyRoute(String name, Map<String, String> query) { }
    public record IntentView(String intentId, String intentState, String transferId, String transferState,
        String targetState, long contextVersion, Instant expiresAt, String routeName, String action,
        String draftId, String draftRevision, String targetId, String targetRevision, String targetDisplayName,
        String profileId, String profileRevision, ReadyRoute readyRoute) { }
    public record TransferView(String transferId, String transferState, String inspectionState, String inspectionId,
        Instant inspectionExpiresAt, ConflictSummary conflictSummary, List<String> allowedActions,
        String profileId, String profileRevision, boolean retryAllowed, int attemptCount, String errorCode) { }
}
