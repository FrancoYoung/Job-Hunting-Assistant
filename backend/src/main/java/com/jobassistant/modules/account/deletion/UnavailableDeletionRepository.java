package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@Repository
@Profile("!mysql & !account-test")
public class UnavailableDeletionRepository implements DeletionRepository {
    @Override public void requireAvailable() { throw new ModuleNotReadyException("account deletion persistence"); }
    @Override public Optional<AccountUser> account(String id,boolean lock) { requireAvailable(); return Optional.empty(); }
    @Override public Optional<Job> job(String id,boolean lock) { requireAvailable(); return Optional.empty(); }
    @Override public Optional<Job> jobForTarget(String id) { requireAvailable(); return Optional.empty(); }
    @Override public List<Job> jobs(long offset,int size) { requireAvailable(); return List.of(); }
    @Override public long countJobs() { requireAvailable(); return 0; }
    @Override public List<Step> steps(String id) { requireAvailable(); return List.of(); }
    @Override public List<Step> lockedSteps(String id) { requireAvailable(); return List.of(); }
    @Override public List<String> boundGuestIds(String id) { requireAvailable(); return List.of(); }
    @Override public List<String> candidates(Instant now,int limit) { requireAvailable(); return List.of(); }
    @Override public void create(String id,String target,String actor,Instant now) { requireAvailable(); }
    @Override public int markDeleting(String id,long version,Instant now) { requireAvailable(); return 0; }
    @Override public void claimStep(Step s,String token,Instant expiry) { requireAvailable(); }
    @Override public void finishStep(Claim c,String state,String error,boolean retry,Instant next) { requireAvailable(); }
    @Override public void exhaustStep(Step s) { requireAvailable(); }
    @Override public void claimFinalizer(Job j,String token,Instant expiry) { requireAvailable(); }
    @Override public void changeJobState(String id,String state,String error,boolean retry,Instant next,boolean release) { requireAvailable(); }
    @Override public void retryFailed(String id,Instant now) { requireAvailable(); }
    @Override public void eraseAccountIdentity(String id,Instant now) { requireAvailable(); }
    @Override public void eraseGuestBindings(String id) { requireAvailable(); }
    @Override public void complete(Job j,String actor,Instant now) { requireAvailable(); }
}
