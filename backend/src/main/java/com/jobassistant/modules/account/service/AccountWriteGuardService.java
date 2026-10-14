package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.repository.AccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountWriteGuardService implements AccountWriteGuard {
    private final AccountRepository accounts;
    public AccountWriteGuardService(AccountRepository accounts) { this.accounts = accounts; }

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
}
