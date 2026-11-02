package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.resume.repository.ResumeStore;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("mysql")
public class ResumeAccountDeletionParticipant implements AccountDeletionParticipant {
    private final ResumeStore store;
    private final AccountDeletionAuthority authority;
    public ResumeAccountDeletionParticipant(ResumeStore store, AccountDeletionAuthority authority) { this.store = store; this.authority = authority; }
    public String module() { return "resume"; }
    public boolean ready() { return store.mode().equals("MYSQL"); }
    @Transactional public DeletionParticipantResult prepare(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.PREPARE); store.list(context.targetUserId()); return DeletionParticipantResult.completed();
    }
    @Transactional public DeletionParticipantResult cleanup(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.CLEANUP); store.deleteOwner(context.targetUserId()); return DeletionParticipantResult.completed();
    }
}
