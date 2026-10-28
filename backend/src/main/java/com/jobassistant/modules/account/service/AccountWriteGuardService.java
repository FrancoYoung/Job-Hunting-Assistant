package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.repository.GuestRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Clock;

@Service
public class AccountWriteGuardService implements AccountWriteGuard {
    private final AccountRepository accounts;
    private final GuestRepository guests;
    private final Clock clock;
    public AccountWriteGuardService(AccountRepository accounts, GuestRepository guests, Clock clock) {
        this.accounts = accounts; this.guests = guests; this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActiveUserForWrite(String persistedOwnerUserId) {
        if (persistedOwnerUserId == null || persistedOwnerUserId.isBlank()) {
            throw new AccountException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "账号不存在");
        }
        var account = accounts.findByIdForUpdate(persistedOwnerUserId).orElseThrow(() ->
            new AccountException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "账号不存在"));
        switch (account.status()) {
            case "ACTIVE" -> { }
            case "DISABLED" -> throw new AccountException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用");
            case "DELETING" -> throw new AccountException(HttpStatus.FORBIDDEN, "ACCOUNT_DELETING", "账号处于删除流程");
            default -> throw new AccountException(HttpStatus.FORBIDDEN, "ACCOUNT_NOT_WRITABLE", "账号不再允许写入");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActiveGuestForWrite(String persistedOwnerGuestId) {
        // Also fail closed for direct/self invocation and transaction managers with synchronization disabled.
        if (!TransactionSynchronizationManager.isActualTransactionActive()
            || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalTransactionStateException("Guest writes require an existing synchronized business transaction");
        }
        writableGuest(persistedOwnerGuestId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void beforeCommit(boolean readOnly) {
                // Keep the same guest row lock until commit; claim/revocation cannot interleave.
                // A long-running transaction must not publish after the fixed expiry deadline.
                writableGuest(persistedOwnerGuestId);
            }
        });
    }

    private void writableGuest(String guestId) {
        if (guestId == null || guestId.isBlank()) throw missingGuest();
        var guest = guests.findByIdForUpdate(guestId).orElseThrow(AccountWriteGuardService::missingGuest);
        if (!guest.isActiveAt(clock.instant())) {
            throw new AccountException(HttpStatus.FORBIDDEN, "GUEST_NOT_WRITABLE", "游客空间已失效或完成绑定，不能继续写入");
        }
    }

    private static AccountException missingGuest() {
        return new AccountException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "游客空间不存在");
    }
}
