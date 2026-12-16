package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import com.jobassistant.modules.profile.api.ProfileOwner;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import java.util.List;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** A's persisted, signed deletion grant is the authority, never a caller-supplied user ID. */
@Component
@Profile("mysql")
public class ProfileAccountDeletionParticipant implements AccountDeletionParticipant {
    private final AccountDeletionAuthority authority;
    private final ProfileRepository profiles;
    private final PdfOriginalRepository originals;
    private final ObjectProvider<ProfileContinuationService> continuations;
    private final ForumService forum;
    @Autowired
    public ProfileAccountDeletionParticipant(AccountDeletionAuthority authority, ProfileRepository profiles, PdfOriginalRepository originals,
                                             ObjectProvider<ProfileContinuationService> continuations, ForumService forum) {
        this.forum = forum;
        this.authority = authority; this.profiles = profiles; this.originals = originals; this.continuations = continuations;
    }
    /** USER-only fixture constructor. Production always requires the real continuation store. */
    public ProfileAccountDeletionParticipant(AccountDeletionAuthority authority, ProfileRepository profiles, PdfOriginalRepository originals) {
        this(authority, profiles, originals, null, null);
    }
    @Override public String module() { return "profile"; }
    @Override public boolean ready() { return continuations != null && continuations.getIfAvailable() != null; }
    @Override @Transactional
    public DeletionParticipantResult prepare(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.PREPARE);
        var sources = authority.sourceGuestIds(context, module());
        var service = continuations == null ? null : continuations.getIfAvailable();
        if (continuations != null && service == null) throw new ModuleNotReadyException("profile continuation persistence");
        if (service != null) {
            service.fenceGuestDraftsForDeletion(context.targetUserId(), sources);
            for (String guestId : service.guestIdsForUser(context.targetUserId(), sources)) originals.list(ProfileOwner.guest(guestId));
        }
        originals.list(context.targetUserId()); profiles.find(context.targetUserId());
        return DeletionParticipantResult.completed();
    }
    @Override @Transactional
    public DeletionParticipantResult cleanup(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.CLEANUP);
        var sources = authority.sourceGuestIds(context, module());
        var service = continuations == null ? null : continuations.getIfAvailable();
        if (continuations != null && service == null) throw new ModuleNotReadyException("profile continuation persistence");
        if (service != null) {
            List<String> guests = service.guestIdsForUser(context.targetUserId(), sources);
            service.deleteContinuationDataForAccount(context.targetUserId(), sources);
            for (String guestId : guests) originals.deleteAll(ProfileOwner.guest(guestId));
        }
        if (forum != null) forum.deleteByAuthor(context.targetUserId());
        originals.deleteAll(context.targetUserId()); profiles.delete(context.targetUserId());
        return DeletionParticipantResult.completed();
    }
}
