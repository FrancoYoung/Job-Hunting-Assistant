package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.domain.AccountUser;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

public interface DeletionRepository {
    void requireAvailable();
    Optional<AccountUser> account(String id, boolean lock);
    Optional<Job> job(String id, boolean lock);
    Optional<Job> jobForTarget(String id);
    List<Job> jobs(long offset, int size);
    long countJobs();
    List<Step> steps(String jobId);
    List<Step> lockedSteps(String jobId);
    List<String> boundGuestIds(String userId);
    List<String> candidates(Instant now, int automaticLimit);
    void create(String jobId, String userId, String actorId, Instant now);
    int markDeleting(String userId, long version, Instant now);
    void claimStep(Step step, String token, Instant expiry);
    void finishStep(Claim claim, String state, String errorCode, boolean retryAllowed, Instant nextRetry);
    void exhaustStep(Step step);
    void claimFinalizer(Job job, String token, Instant expiry);
    void changeJobState(String jobId, String state, String errorCode, boolean retryAllowed, Instant nextRetry, boolean releaseLease);
    void retryFailed(String jobId, Instant now);
    void eraseAccountIdentity(String userId, Instant now);
    void eraseGuestBindings(String userId);
    void complete(Job job, String actorId, Instant now);
}
