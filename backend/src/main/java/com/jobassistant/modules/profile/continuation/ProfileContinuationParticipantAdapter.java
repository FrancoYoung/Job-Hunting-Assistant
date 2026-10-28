package com.jobassistant.modules.profile.continuation;

import com.jobassistant.modules.account.api.CurrentActor;
import com.jobassistant.modules.account.api.orchestration.ProfileContinuationParticipant;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Register exactly one real participant when durable B storage is enabled. */
@Component @Profile("mysql")
public class ProfileContinuationParticipantAdapter implements ProfileContinuationParticipant {
    private final ProfileContinuationService service;
    public ProfileContinuationParticipantAdapter(ProfileContinuationService service) { this.service=service; }
    public DraftReference validateDraft(CurrentActor actor,DraftReference draft) { return service.validateDraft(actor,draft); }
    public ProfileInspection inspect(ProfileTransferContext transfer) { return service.inspect(transfer); }
    public ProfileApplyResult apply(ProfileApplyContext context) { return service.apply(context); }
}
