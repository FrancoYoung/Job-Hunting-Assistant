package com.jobassistant.modules.account.continuation.service;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.continuation.repository.JdbcContinuationRepository;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContinuationCleanupService implements AccountContinuationCleanup {
    private final AccountDeletionAuthority authority;
    private final ObjectProvider<JdbcContinuationRepository> stores;
    public ContinuationCleanupService(AccountDeletionAuthority authority,ObjectProvider<JdbcContinuationRepository> stores) { this.authority=authority; this.stores=stores; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void cleanup(DeletionTaskContext context) {
        authority.lockForWrite(context,"account",DeletionPhase.FINALIZE);
        JdbcContinuationRepository store=stores.getIfAvailable();
        if(store==null) throw new ModuleNotReadyException("account continuation persistence");
        store.cleanupUser(context.targetUserId());
    }
}
