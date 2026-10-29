package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.resume.repository.ResumeRepository;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Signed A orchestration; wait for compiler cleanup as well as deleting private DB artifacts. */
@Component
@Profile("mysql")
public class ResumeDeletionParticipant implements AccountDeletionParticipant {
    private final ResumeRepository repository;
    private final AccountDeletionAuthority authority;
    private final TransactionTemplate transaction;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PdfExportService exportJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ResumeGenerationService generationJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jobassistant.modules.resume.service.ai.ResumeAiCollaborationService aiJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ResumePhotoService photoJobs;
    public ResumeDeletionParticipant(ResumeRepository repository, AccountDeletionAuthority authority,
            PlatformTransactionManager manager, Clock clock) {
        this.repository = repository; this.authority = authority;
        this.transaction = new TransactionTemplate(manager); this.clock = clock;
    }
    public String module() { return "resume"; }
    public boolean ready() { return true; }
    public DeletionParticipantResult prepare(DeletionTaskContext context) {
        transaction.execute(s -> {
            authority.lockForWrite(context, module(), DeletionPhase.PREPARE);
            repository.prepareOwnerDeletion(context.targetUserId(), clock.instant());
            // All publication paths recheck account + document + task state; cancelled work cannot publish late.
            return DeletionParticipantResult.completed();
        });
        authority.requireValid(context, module(), DeletionPhase.PREPARE);
        if (photoJobs != null && !photoJobs.cancelOwner(context.targetUserId()))
            return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        if (aiJobs != null && !aiJobs.cancelOwner(context.targetUserId()))
            return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        if (generationJobs != null && !generationJobs.cancelOwner(context.targetUserId()))
            return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        if (exportJobs != null && !exportJobs.cancelOwner(context.targetUserId()))
            return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        return DeletionParticipantResult.completed();
    }
    public DeletionParticipantResult cleanup(DeletionTaskContext context) {
        if (photoJobs != null) {
            authority.requireValid(context, module(), DeletionPhase.CLEANUP);
            if (!photoJobs.cancelOwner(context.targetUserId()))
                return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        }
        if (aiJobs != null) {
            authority.requireValid(context, module(), DeletionPhase.CLEANUP);
            if (!aiJobs.cancelOwner(context.targetUserId())) return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        }
        if (generationJobs != null) {
            authority.requireValid(context, module(), DeletionPhase.CLEANUP);
            if (!generationJobs.cancelOwner(context.targetUserId()))
                return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        }
        if (exportJobs != null) {
            authority.requireValid(context, module(), DeletionPhase.CLEANUP);
            if (!exportJobs.cancelOwner(context.targetUserId()))
                return new DeletionParticipantResult(DeletionParticipantResult.State.IN_PROGRESS, null, true);
        }
        return transaction.execute(s -> {
            authority.lockForWrite(context, module(), DeletionPhase.CLEANUP);
            repository.deleteOwner(context.targetUserId());
            if (repository.countOwnerData(context.targetUserId()) != 0) throw new IllegalStateException("Resume cleanup incomplete");
            return DeletionParticipantResult.completed();
        });
    }
}
