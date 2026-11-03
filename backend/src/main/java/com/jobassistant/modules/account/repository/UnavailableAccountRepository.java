package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.api.AdminUserSummary;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.time.Instant;
import java.util.List;

@Repository
@Profile("!mysql & !account-test")
public class UnavailableAccountRepository implements AccountRepository {
    @Override
    public void requireAvailable() {
        throw new ModuleNotReadyException("account persistence (start with the mysql profile)");
    }

    @Override
    public Optional<AccountUser> findById(String userId) {
        requireAvailable();
        return Optional.empty();
    }

    @Override
    public Optional<AccountUser> findByUsernameNormalized(String usernameNormalized) {
        requireAvailable();
        return Optional.empty();
    }

    @Override
    public void insert(AccountUser user) {
        requireAvailable();
    }

    @Override public List<AdminUserSummary> listUsers(String query, String status, long offset, int size) {
        requireAvailable(); return List.of();
    }
    @Override public long countUsers(String query, String status) {
        requireAvailable(); return 0;
    }
    @Override public Optional<AccountUser> findByIdForUpdate(String userId) {
        requireAvailable(); return Optional.empty();
    }
    @Override public int updateStatus(String userId, String status, long expectedVersion, Instant now) {
        requireAvailable(); return 0;
    }
    @Override public int updatePassword(String userId, String passwordHash, long expectedVersion, Instant now) {
        requireAvailable(); return 0;
    }
    @Override public Optional<byte[]> findAvatar(String userId) { requireAvailable(); return Optional.empty(); }
    @Override public int updateAvatar(String userId, byte[] png, Instant now) { requireAvailable(); return 0; }
    @Override public void appendAudit(String actorId, String action, String targetId, Instant occurredAt, String requestId) {
        requireAvailable();
    }
    @Override public void lockAdministratorBootstrap() { requireAvailable(); }
    @Override public long countAdministrators() { requireAvailable(); return 0; }
    @Override public int promoteBootstrapAdministrator(String userId) { requireAvailable(); return 0; }
}
