package com.jobassistant.modules.account.api.orchestration;

/**
 * Data owners call this inside their write transaction, before locking their own rows.
 * The ID must come from an authorized resource or persisted task, never unverified HTTP input.
 * This checks account writability, not resource ownership or caller permission.
 * When both subjects are needed, lock USER first, then GUEST, then the module's own rows.
 * A GUEST-only write must not later acquire a USER lock in the same transaction.
 */
public interface AccountWriteGuard {
    void requireActiveUserForWrite(String persistedOwnerUserId);
    /** ACTIVE, unbound and unexpired through commit. Does not grant ownership or migration authority. */
    void requireActiveGuestForWrite(String persistedOwnerGuestId);
}
