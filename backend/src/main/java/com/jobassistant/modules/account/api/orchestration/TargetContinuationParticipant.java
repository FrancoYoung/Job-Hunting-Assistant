package com.jobassistant.modules.account.api.orchestration;

import com.jobassistant.modules.account.api.CurrentActor;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;

/** Implemented by C when ready; public targets and private JD ownership are validated here. */
public interface TargetContinuationParticipant {
    TargetReference validateTarget(CurrentActor actor, TargetReference target);
    /**
     * operationId is stable for intentId/contextVersion; C reuses private target ownership mappings across intents.
     * Writes/publication take AccountWriteGuard first; cancelled/old selections must not overwrite a newer selection.
     */
    TargetContinuationResult continueTarget(TargetContinuationContext context);
}
