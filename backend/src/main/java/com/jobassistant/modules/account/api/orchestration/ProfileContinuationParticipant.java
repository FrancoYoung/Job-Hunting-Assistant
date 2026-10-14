package com.jobassistant.modules.account.api.orchestration;

import com.jobassistant.modules.account.api.CurrentActor;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;

/** Implemented by B when ready. Validation includes ownership and the exact opaque source revision. */
public interface ProfileContinuationParticipant {
    DraftReference validateDraft(CurrentActor actor, DraftReference draft);
    ProfileInspection inspect(ProfileTransferContext transfer);
    /**
     * B must persist idempotence by transferId, verify revisions and the opaque resolution token, and preserve fact confirmation.
     * Repeated calls report the existing operation, including RUNNING, rather than starting a second migration.
     * Every write/publication takes AccountWriteGuard first, so deletion can isolate late external work.
     */
    ProfileApplyResult apply(ProfileApplyContext context);
}
