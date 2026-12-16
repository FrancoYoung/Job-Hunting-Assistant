package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.aitools.repository.CopilotStore;
import com.jobassistant.modules.aitools.repository.ResumeAdoptionQueue;
import java.io.IOException;
import java.util.LinkedHashSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Owner E deletion participant: cleans AI conversations, scores, adoption queue, and local ID photos. */
@Component
@Profile("mysql")
public class AiToolsAccountDeletionParticipant implements AccountDeletionParticipant {
    private final CopilotStore store;
    private final ObjectProvider<ResumeAdoptionQueue> queue;
    private final ObjectProvider<PhotoService> photos;
    private final AccountDeletionAuthority authority;

    public AiToolsAccountDeletionParticipant(CopilotStore store, ObjectProvider<ResumeAdoptionQueue> queue,
                                             ObjectProvider<PhotoService> photos, AccountDeletionAuthority authority) {
        this.store = store;
        this.queue = queue;
        this.photos = photos;
        this.authority = authority;
    }

    @Override public String module() { return "aitools"; }
    @Override public boolean ready() { return store.persistent(); }

    @Override @Transactional
    public DeletionParticipantResult prepare(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.PREPARE);
        authority.sourceGuestIds(context, module());
        return DeletionParticipantResult.completed();
    }

    @Override @Transactional
    public DeletionParticipantResult cleanup(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.CLEANUP);
        var owners = new LinkedHashSet<String>();
        owners.add("USER:" + context.targetUserId());
        owners.add(context.targetUserId());
        for (String guestId : authority.sourceGuestIds(context, module())) {
            owners.add("GUEST:" + guestId);
            owners.add(guestId);
        }
        var adoptionQueue = queue.getIfAvailable();
        var photoService = photos.getIfAvailable();
        for (String owner : owners) {
            if (adoptionQueue != null) adoptionQueue.deleteOwner(owner);
            store.deleteOwner(owner);
            if (photoService != null) {
                try { photoService.deleteOwner(owner); }
                catch (IOException e) {
                    return new DeletionParticipantResult(DeletionParticipantResult.State.RETRY_REQUIRED, "PHOTO_CLEANUP_FAILED", true);
                }
            }
        }
        return DeletionParticipantResult.completed();
    }
}
