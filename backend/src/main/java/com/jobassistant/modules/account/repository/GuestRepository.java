package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountGuest;
import java.util.Optional;
import java.time.Instant;

/** Guest identity persistence only. Binding and profile migration will be implemented separately. */
public interface GuestRepository {
    default void requireAvailable() { }
    Optional<AccountGuest> findByTokenHash(String tokenHash);
    Optional<AccountGuest> findById(String guestId);
    void insert(AccountGuest guest);
    /** Compare-and-set revocation; false means the identity changed and must be read again. */
    boolean revokeActive(String guestId, long expectedVersion);
    Optional<AccountGuest> findByIdForUpdate(String guestId);
    boolean bindActive(String guestId, String userId, long expectedVersion, Instant now);
}
