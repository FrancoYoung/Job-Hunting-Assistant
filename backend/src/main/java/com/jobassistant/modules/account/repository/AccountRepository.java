package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.api.AdminUserSummary;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Account storage belongs exclusively to A. */
public interface AccountRepository {
    Optional<AccountUser> findById(String userId);
    Optional<AccountUser> findByUsernameNormalized(String usernameNormalized);
    void insert(AccountUser user);
    List<AdminUserSummary> listUsers(String query, String status, long offset, int size);
    long countUsers(String query, String status);
    Optional<AccountUser> findByIdForUpdate(String userId);
    int updateStatus(String userId, String status, long expectedVersion, Instant now);
    int updatePassword(String userId, String passwordHash, long expectedVersion, Instant now);
    Optional<byte[]> findAvatar(String userId);
    int updateAvatar(String userId, byte[] png, Instant now);
    void appendAudit(String actorId, String action, String targetId, Instant occurredAt, String requestId);
    void lockAdministratorBootstrap();
    long countAdministrators();
    int promoteBootstrapAdministrator(String userId);

    /** The database-free local profile must not pretend that accounts are persisted. */
    default void requireAvailable() {
    }
}
