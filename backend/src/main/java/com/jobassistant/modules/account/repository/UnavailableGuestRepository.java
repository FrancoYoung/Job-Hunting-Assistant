package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.util.Optional;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!mysql & !account-test")
public class UnavailableGuestRepository implements GuestRepository {
    @Override
    public void requireAvailable() {
        throw new ModuleNotReadyException("guest identity persistence (start with the mysql profile)");
    }
    @Override public Optional<AccountGuest> findByTokenHash(String tokenHash) {
        requireAvailable(); return Optional.empty();
    }
    @Override public Optional<AccountGuest> findById(String guestId) {
        requireAvailable(); return Optional.empty();
    }
    @Override public void insert(AccountGuest guest) { requireAvailable(); }
    @Override public boolean revokeActive(String guestId, long expectedVersion) { requireAvailable(); return false; }
    @Override public Optional<AccountGuest> findByIdForUpdate(String guestId) { requireAvailable(); return Optional.empty(); }
    @Override public boolean bindActive(String guestId, String userId, long expectedVersion, Instant now) { requireAvailable(); return false; }
}
