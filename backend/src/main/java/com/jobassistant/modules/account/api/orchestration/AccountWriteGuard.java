package com.jobassistant.modules.account.api.orchestration;

/**
 * Data owners call this inside their write transaction, before locking their own rows.
 * The ID must come from an authorized resource or persisted task, never unverified HTTP input.
 * This checks account writability, not resource ownership or caller permission.
 */
public interface AccountWriteGuard {
    void requireActiveUserForWrite(String persistedOwnerUserId);
}
