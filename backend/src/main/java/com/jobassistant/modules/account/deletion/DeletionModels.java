package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.AdminUserSummary;
import com.jobassistant.modules.account.api.orchestration.DeletionPhase;
import java.time.Instant;
import java.util.List;

public final class DeletionModels {
    private DeletionModels() { }
    public record Dependency(String module, boolean ready) { }
    public record Preview(AdminUserSummary user, long expectedVersion, List<Dependency> dependencies,
        boolean canDelete, String blockReason, List<String> impactCategories, String existingJobId) { }
    public record StepView(String module, DeletionPhase phase, String state, int attemptCount,
        String errorCode, boolean retryAllowed, Instant nextRetryAt) { }
    public record JobView(String jobId, String targetUserId, String state, String accountStatus,
        List<StepView> steps, boolean retryAllowed, Instant createdAt, Instant completedAt, String errorCode) { }
    public record JobPage(List<JobView> items, int page, int size, long total) { }
    public record Job(String id, String targetUserId, String requestedBy, String state, Instant createdAt,
        Instant completedAt, String claimToken, Instant leaseUntil, long rowVersion, int automaticAttempts,
        String errorCode, boolean retryAllowed, Instant nextRetryAt) { }
    public record Step(String jobId, String module, DeletionPhase phase, String state, int attemptCount,
        int automaticAttempts, String claimToken, Instant leaseUntil, long rowVersion, String errorCode,
        boolean retryAllowed, Instant nextRetryAt) { }
    public record Claim(String jobId, String targetUserId, String module, DeletionPhase phase,
        String claimToken, long rowVersion, Instant leaseUntil, int automaticAttempts) { }
}
