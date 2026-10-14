package com.jobassistant.modules.account.api.orchestration;

/** A-only context cleanup; a signed, current FINALIZE lease is mandatory. No other module's data is touched. */
public interface AccountContinuationCleanup {
    void cleanup(DeletionTaskContext context);
}
