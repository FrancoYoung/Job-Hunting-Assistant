package com.jobassistant.modules.account.api.orchestration;

import java.util.List;

public interface AccountDeletionAuthority {
    /** Check before remote effects and before publication; the persisted lease and signature must still match. */
    void requireValid(DeletionTaskContext context, String expectedModule, DeletionPhase expectedPhase);
    /** Requires the caller's transaction; locks account before the caller touches its own business tables. */
    void lockForWrite(DeletionTaskContext context, String expectedModule, DeletionPhase expectedPhase);
    /** MANDATORY transaction, PREPARE/CLEANUP only. Covers bound guests even if their migration never finished. */
    List<String> sourceGuestIds(DeletionTaskContext context, String expectedModule);
}
