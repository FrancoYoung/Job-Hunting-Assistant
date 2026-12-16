package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@Service
public class DeletionService {
    private final AccountApi identities;
    private final DeletionRepository repository;
    private final DeletionRegistry registry;
    private final DeletionContextAuthority authority;
    private final PlatformTransactionManager transactions;
    private final DeletionProperties properties;
    private final Clock clock;
    public DeletionService(AccountApi identities,DeletionRepository repository,DeletionRegistry registry,DeletionContextAuthority authority,
        ObjectProvider<PlatformTransactionManager> managers,DeletionProperties properties,Clock clock) {
        this.identities=identities; this.repository=repository; this.registry=registry; this.authority=authority;
        this.transactions=managers.getIfUnique(); this.properties=properties; this.clock=clock;
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MILLIS); }
    private <T> T transaction(Supplier<T> action) {
        repository.requireAvailable(); if (transactions==null) throw new ModuleNotReadyException("account deletion transactions");
        return new TransactionTemplate(transactions).execute(ignored->action.get());
    }
    private CurrentUser administrator() {
        CurrentUser actor=identities.currentUser(); if (!"ADMIN".equals(actor.role())) throw forbidden(); return actor;
    }
    private AccountUser target(String id,boolean lock,CurrentUser actor) {
        if (actor.userId().equals(id)) throw forbidden();
        AccountUser user=repository.account(id,lock).orElseThrow(DeletionService::notFound);
        if (!"STUDENT".equals(user.role())) throw forbidden(); return user;
    }
    public Preview preview(String userId) {
        var actor=administrator(); var user=target(userId,false,actor);
        var existing=repository.jobForTarget(userId).orElse(null);
        var dependencies=registry.dependencies(); boolean ready=dependencies.stream().allMatch(Dependency::ready);
        boolean deletable=Set.of("ACTIVE","DISABLED").contains(user.status())&&existing==null;
        return new Preview(user.adminSummary(),user.rowVersion(),dependencies,ready&&deletable,
            !deletable?"ACCOUNT_STATE_CONFLICT":ready?null:"DEPENDENCY_NOT_READY",
            List.of("ACCOUNT_CREDENTIALS","GUEST_AND_FLOW_REFERENCES","JOB_APPLICATIONS","PROFILE_DATA_AND_UPLOADS","PRIVATE_JOB_TARGETS",
                "RESUMES_VERSIONS_EXPORTS","AI_CHATS_AND_PHOTOS"),existing==null?null:existing.id());
    }
    public JobView submit(String userId,String confirmation,Long expectedVersion) {
        var actor=administrator();
        return transaction(()-> {
            var user=target(userId,true,actor); var existing=repository.jobForTarget(userId).orElse(null);
            if (existing!=null) return view(existing);
            if (expectedVersion==null || expectedVersion<1 || !Objects.equals(confirmation,user.username()))
                throw AccountException.invalidFields(Map.of("confirmationUsername","请输入要删除的账号用户名并确认当前版本"));
            if (user.rowVersion()!=expectedVersion) throw conflict("REVISION_CONFLICT","账号已更新，请重新获取删除预览");
            if (!Set.of("ACTIVE","DISABLED").contains(user.status())) throw conflict("ACCOUNT_STATE_CONFLICT","该账号不能受理删除");
            registry.requireReady(); String id=UUID.randomUUID().toString(); Instant now=now();
            if (repository.markDeleting(userId,expectedVersion,now)!=1) throw conflict("REVISION_CONFLICT","账号已更新，请刷新");
            repository.create(id,userId,actor.userId(),now);
            return view(repository.job(id,false).orElseThrow());
        });
    }
    public JobView get(String jobId) { administrator(); return view(repository.job(jobId,false).orElseThrow(DeletionService::notFound)); }
    public JobPage list(int page,int size) {
        administrator(); if (page<1||page>1_000_000||size<1||size>100) throw AccountException.invalidFields(Map.of("page","页码须大于 0，每页 1–100 条"));
        return transaction(()->new JobPage(repository.jobs((long)(page-1)*size,size).stream().map(this::view).toList(),page,size,repository.countJobs()));
    }
    public JobView retry(String jobId) {
        administrator(); return transaction(()-> {
            var seen=repository.job(jobId,false).orElseThrow(DeletionService::notFound);
            repository.account(seen.targetUserId(),true).orElseThrow(DeletionService::notFound);
            var job=repository.job(jobId,true).orElseThrow(); var current=view(job);
            if (!current.retryAllowed()) throw conflict("DELETION_NOT_RETRYABLE","任务当前无需重试或不能重试");
            registry.requireReady(); repository.retryFailed(jobId,now()); return view(repository.job(jobId,false).orElseThrow());
        });
    }
    private JobView view(Job job) {
        var steps=repository.steps(job.id());
        boolean retry=("RETRY_REQUIRED".equals(job.state())||"BLOCKED_DEPENDENCY".equals(job.state()))
            &&(job.retryAllowed()||steps.stream().anyMatch(s->s.retryAllowed()&&Set.of("RETRY_REQUIRED","BLOCKED_DEPENDENCY").contains(s.state())));
        return new JobView(job.id(),job.targetUserId(),job.state(),repository.account(job.targetUserId(),false).map(AccountUser::status).orElse("UNKNOWN"),
            steps.stream().map(s->new StepView(s.module(),s.phase(),s.state(),s.attemptCount(),s.errorCode(),s.retryAllowed(),s.nextRetryAt())).toList(),
            retry,job.createdAt(),job.completedAt(),job.errorCode());
    }
    public Claim claimNext() {
        for (String id:repository.candidates(now(),properties.automaticAttempts)) {
            Claim claimed=transaction(()->claim(id)); if (claimed!=null) return claimed;
        } return null;
    }
    private Claim claim(String id) {
        var seen=repository.job(id,false).orElse(null); if (seen==null) return null;
        var account=repository.account(seen.targetUserId(),true).orElse(null);
        if (account==null||!"DELETING".equals(account.status())) return null;
        var job=repository.job(id,true).orElseThrow(); if ("COMPLETED".equals(job.state())) return null;
        var steps=repository.steps(id); Instant now=now(); Instant expiry=now.plus(properties.lease); String token=UUID.randomUUID().toString();
        if (steps.stream().allMatch(s->"COMPLETED".equals(s.state()))) {
            if (job.claimToken()!=null&&job.leaseUntil().isAfter(now)) return null;
            if (job.nextRetryAt()!=null&&job.nextRetryAt().isAfter(now)) return null;
            if (job.automaticAttempts()>=properties.automaticAttempts) {
                repository.changeJobState(id,"RETRY_REQUIRED","WORKER_INTERRUPTED",true,null,true); return null;
            }
            repository.claimFinalizer(job,token,expiry);
            return new Claim(id,job.targetUserId(),"account",DeletionPhase.FINALIZE,token,job.rowVersion()+1,expiry,job.automaticAttempts()+1);
        }
        DeletionPhase phase=steps.stream().anyMatch(s->s.phase()==DeletionPhase.PREPARE&&!"COMPLETED".equals(s.state()))?DeletionPhase.PREPARE:DeletionPhase.CLEANUP;
        for (var step:steps) {
            if (step.phase()!=phase||"COMPLETED".equals(step.state())) continue;
            boolean expired="RUNNING".equals(step.state())&&step.leaseUntil()!=null&&!step.leaseUntil().isAfter(now);
            boolean eligible="PENDING".equals(step.state())||expired||(step.retryAllowed()&&step.nextRetryAt()!=null&&!step.nextRetryAt().isAfter(now));
            if (!eligible) continue;
            if (step.automaticAttempts()>=properties.automaticAttempts) {
                if (expired) { repository.exhaustStep(step); aggregate(id); } continue;
            }
            repository.claimStep(step,token,expiry);
            repository.changeJobState(id,phase==DeletionPhase.PREPARE?"PREPARING":"CLEANING",null,false,null,false);
            return new Claim(id,job.targetUserId(),step.module(),phase,token,step.rowVersion()+1,expiry,step.automaticAttempts()+1);
        } return null;
    }
    public boolean finish(Claim claim,DeletionParticipantResult result) {
        return transaction(()-> {
            var account=repository.account(claim.targetUserId(),true).orElseThrow();
            var job=repository.job(claim.jobId(),true).orElseThrow();
            if (!job.targetUserId().equals(claim.targetUserId())||!"STUDENT".equals(account.role())||!"DELETING".equals(account.status())) return false;
            var step=repository.steps(job.id()).stream().filter(s->s.module().equals(claim.module())&&s.phase()==claim.phase()).findFirst().orElseThrow();
            if (!"RUNNING".equals(step.state())||step.rowVersion()!=claim.rowVersion()||!Objects.equals(step.claimToken(),claim.claimToken())
                ||!claim.leaseUntil().isAfter(now())||"COMPLETED".equals(job.state())) return false;
            String state=result.state().name(); String error=result.errorCode(); boolean retry=result.retryAllowed(); Instant next=null;
            if (result.state()!=DeletionParticipantResult.State.COMPLETED) {
                if (result.state()==DeletionParticipantResult.State.IN_PROGRESS) retry=true;
                if (retry&&claim.automaticAttempts()<properties.automaticAttempts) next=now().plus(properties.backoff.multipliedBy(claim.automaticAttempts()));
                else if (result.state()==DeletionParticipantResult.State.IN_PROGRESS) { state="RETRY_REQUIRED"; error="PARTICIPANT_PENDING"; }
            }
            repository.finishStep(claim,state,error,retry,next); aggregate(job.id()); return true;
        });
    }
    private void aggregate(String id) {
        var steps=repository.steps(id); String state; String error=null; boolean retry=false;
        if (steps.stream().allMatch(s->"COMPLETED".equals(s.state()))) state="FINALIZING";
        else if (steps.stream().anyMatch(s->Set.of("RETRY_REQUIRED","BLOCKED_DEPENDENCY").contains(s.state()))) {
            state=steps.stream().anyMatch(s->"BLOCKED_DEPENDENCY".equals(s.state()))?"BLOCKED_DEPENDENCY":"RETRY_REQUIRED";
            retry=steps.stream().anyMatch(s->s.retryAllowed()&&Set.of("RETRY_REQUIRED","BLOCKED_DEPENDENCY").contains(s.state()));
        } else state=steps.stream().allMatch(s->s.phase()!=DeletionPhase.PREPARE||"COMPLETED".equals(s.state()))?"CLEANING":"PREPARING";
        repository.changeJobState(id,state,error,retry,null,false);
    }
    public boolean finalizeClaim(Claim claim) {
        return transaction(()-> {
            repository.account(claim.targetUserId(),true).orElseThrow(); var job=repository.job(claim.jobId(),true).orElseThrow();
            if (!currentFinalizer(job,claim)) return false;
            var context=authority.issue(claim); authority.lockForWrite(context,"account",DeletionPhase.FINALIZE);
            if (repository.steps(job.id()).stream().anyMatch(s->!"COMPLETED".equals(s.state()))) throw new IllegalStateException("Incomplete deletion steps");
            registry.cleanupReferences(context); authority.requireValid(context,"account",DeletionPhase.FINALIZE);
            repository.eraseGuestBindings(claim.targetUserId()); repository.eraseAccountIdentity(claim.targetUserId(),now());
            repository.complete(job,job.requestedBy(),now()); return true;
        });
    }
    public void failFinalizer(Claim claim,String code) {
        transaction(()-> {
            repository.account(claim.targetUserId(),true).orElseThrow(); var job=repository.job(claim.jobId(),true).orElseThrow();
            if (currentFinalizer(job,claim)) repository.changeJobState(job.id(),"DEPENDENCY_NOT_READY".equals(code)?"BLOCKED_DEPENDENCY":"RETRY_REQUIRED",code,true,
                job.automaticAttempts()<properties.automaticAttempts?now().plus(properties.backoff.multipliedBy(job.automaticAttempts())):null,true);
            return null;
        });
    }
    private boolean currentFinalizer(Job job,Claim claim) {
        return "FINALIZING".equals(job.state())&&job.rowVersion()==claim.rowVersion()&&Objects.equals(job.claimToken(),claim.claimToken())&&claim.leaseUntil().isAfter(now());
    }
    private static AccountException forbidden() { return new AccountException(HttpStatus.FORBIDDEN,"FORBIDDEN","当前账号无权执行此操作"); }
    private static AccountException notFound() { return new AccountException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND","账号或任务不存在"); }
    private static AccountException conflict(String code,String message) { return new AccountException(HttpStatus.CONFLICT,code,message); }
}
