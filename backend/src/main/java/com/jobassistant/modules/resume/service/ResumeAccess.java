package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.function.Supplier;

@Component
public class ResumeAccess {
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final ObjectProvider<PlatformTransactionManager> transactions;
    public ResumeAccess(AccountApi accounts, AccountWriteGuard guard, ObjectProvider<PlatformTransactionManager> transactions) {
        this.accounts = accounts; this.guard = guard; this.transactions = transactions;
    }
    public String owner() {
        var user = accounts.currentUser();
        if (user == null || user.userId() == null || user.userId().isBlank())
            throw new ResumeException(401, "UNAUTHENTICATED", "请登录后使用简历工作台。");
        return user.userId();
    }
    public <T> T write(String owner, Supplier<T> action) {
        if (!owner.equals(owner())) throw ResumeException.missing();
        var manager = transactions.getIfAvailable();
        if (manager == null) throw new ModuleNotReadyException("account persistence (start with mysql)");
        return new TransactionTemplate(manager).execute(status -> {
            guard.requireActiveUserForWrite(owner);
            return action.get();
        });
    }
}
