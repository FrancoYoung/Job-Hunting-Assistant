package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.service.AccountException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronization;
import java.time.Clock;
import java.util.List;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@Service
public class DeletionContextAuthority implements AccountDeletionAuthority {
    private final DeletionTaskContext.Issuer issuer = new DeletionTaskContext.Issuer();
    private final DeletionRepository repository;
    private final Clock clock;
    public DeletionContextAuthority(DeletionRepository repository, Clock clock) { this.repository=repository; this.clock=clock; }
    public DeletionTaskContext issue(Claim claim) {
        return issuer.issue(claim.jobId(),claim.targetUserId(),claim.module(),claim.phase(),claim.claimToken(),claim.rowVersion(),claim.leaseUntil());
    }
    @Override public void requireValid(DeletionTaskContext context,String module,DeletionPhase phase) { verify(context,module,phase,false); }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void lockForWrite(DeletionTaskContext context,String module,DeletionPhase phase) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw invalid();
        verify(context,module,phase,true);
        // A participant transaction that outlives its grant must roll back before publishing its writes.
        // FINALIZE consumes the grant by clearing identity/job state inside A's own short transaction.
        if (phase!=DeletionPhase.FINALIZE&&TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void beforeCommit(boolean readOnly) { verify(context,module,phase,false); }
            });
        }
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public List<String> sourceGuestIds(DeletionTaskContext context,String expectedModule) {
        if (context==null || !DeletionRegistry.MODULES.contains(expectedModule)
            || !(context.phase()==DeletionPhase.PREPARE||context.phase()==DeletionPhase.CLEANUP)) throw invalid();
        lockForWrite(context,expectedModule,context.phase());
        return List.copyOf(repository.boundGuestIds(context.targetUserId()));
    }
    private void verify(DeletionTaskContext c,String module,DeletionPhase phase,boolean lock) {
        if (c==null || module==null || phase==null || !issuer.verifies(c) || !module.equals(c.module()) || phase!=c.phase() || !c.expiresAt().isAfter(clock.instant())) throw invalid();
        var account=repository.account(c.targetUserId(),lock).orElseThrow(DeletionContextAuthority::invalid);
        if (!"STUDENT".equals(account.role()) || !"DELETING".equals(account.status())) throw invalid();
        var job=repository.job(c.deletionId(),lock).orElseThrow(DeletionContextAuthority::invalid);
        if (!job.targetUserId().equals(c.targetUserId()) || "COMPLETED".equals(job.state())) throw invalid();
        if (phase==DeletionPhase.FINALIZE) {
            if (!"account".equals(module) || !"FINALIZING".equals(job.state()) || job.rowVersion()!=c.leaseVersion()
                || !c.claimToken().equals(job.claimToken()) || !c.expiresAt().equals(job.leaseUntil())) throw invalid();
        } else {
            var step=(lock?repository.lockedSteps(job.id()):repository.steps(job.id())).stream().filter(s->s.module().equals(module)&&s.phase()==phase).findFirst()
                .orElseThrow(DeletionContextAuthority::invalid);
            if (!"RUNNING".equals(step.state()) || step.rowVersion()!=c.leaseVersion() || !c.claimToken().equals(step.claimToken())
                || !c.expiresAt().equals(step.leaseUntil())) throw invalid();
        }
    }
    private static AccountException invalid() {
        return new AccountException(HttpStatus.FORBIDDEN,"DELETION_CONTEXT_INVALID","账号清理任务凭据已失效");
    }
}
