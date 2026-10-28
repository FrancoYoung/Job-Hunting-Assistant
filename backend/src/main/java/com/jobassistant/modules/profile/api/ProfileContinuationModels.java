package com.jobassistant.modules.profile.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;

/** B-owned draft and conflict views. Receipt/resolution credentials never belong in URLs or logs. */
public final class ProfileContinuationModels {
    private ProfileContinuationModels() {}
    public record SaveDraft(@Min(0) long expectedRevision, @NotNull @Valid ProfileDocument document) {}
    public record ReceiptRequest(@NotBlank @Size(max=100) String draftId, @NotBlank @Size(max=128) String revision) {}
    public record ReceiptResult(String receipt, Instant expiresAt) {
        @Override public String toString() { return "ReceiptResult[redacted]"; }
    }
    public record ClaimRequest(@NotBlank @Size(max=512) String receipt) {
        @Override public String toString() { return "ClaimRequest[redacted]"; }
    }
    public record ResolutionRequest(@NotBlank @Size(max=100) String inspectionId, @NotNull ProfileTransferApi.Strategy strategy) {}
    public record ResolutionResult(String resolutionToken) {
        @Override public String toString() { return "ResolutionResult[redacted]"; }
    }
    public record ApplyRequest(@NotBlank @Size(max=100) String inspectionId, @Size(max=512) String resolutionToken) {
        @Override public String toString() { return "ApplyRequest[redacted]"; }
    }
    public record Review(String transferId, String inspectionId, Instant expiresAt, ProfileDocument guest,
                         ProfileDocument account, boolean completed, ProfileDocument result, String origin) {}
    public record TransferSummary(String transferId, String inspectionId, Instant expiresAt, boolean completed, String origin) {}
}
