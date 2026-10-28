package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.function.Supplier;

/** Uses A's public identity and publication guard; never accepts an owner from the browser. */
@Component
public class AiToolsAccountAccess {
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final ObjectProvider<PlatformTransactionManager> transactions;
    public AiToolsAccountAccess(AccountApi accounts, AccountWriteGuard guard, ObjectProvider<PlatformTransactionManager> transactions) {
        this.accounts = accounts; this.guard = guard; this.transactions = transactions;
    }
    public String owner() {
        com.jobassistant.modules.account.api.CurrentActor actor;
        try { actor = accounts.currentActor(); }
        catch (ModuleNotReadyException e) { throw e; }
        catch (RuntimeException e) { throw new CopilotException(401, "UNAUTHENTICATED", "请登录后使用 AI 工具。"); }
        if (actor == null || !"USER".equals(actor.kind()) || actor.user() == null)
            throw new CopilotException(401, "UNAUTHENTICATED", "请登录后使用 AI 工具。");
        return "USER:" + actor.user().userId();
    }
    public <T> T publish(String owner, Supplier<T> action) {
        if (!owner.startsWith("USER:")) throw new CopilotException(404, "NOT_FOUND", "资源不属于当前账号。");
        String userId = owner.substring(5);
        try { accounts.requireOwner("USER", userId); }
        catch (RuntimeException e) { throw new CopilotException(404, "NOT_FOUND", "资源不属于当前账号。"); }
        var manager = transactions.getIfAvailable();
        if (manager == null) throw new ModuleNotReadyException("account persistence (start with mysql)");
        try { return new TransactionTemplate(manager).execute(status -> {
            try { guard.requireActiveUserForWrite(userId); }
            catch (ModuleNotReadyException e) { throw e; }
            catch (org.springframework.dao.DataAccessException e) { throw new CopilotException(503, "ACCOUNT_STORAGE_UNAVAILABLE", "账号服务暂不可用，请稍后重试。"); }
            catch (RuntimeException e) { throw new CopilotException(403, "ACCOUNT_NOT_WRITABLE", "账号当前不可写入，请重新确认登录状态。"); }
            return action.get();
        }); } catch (org.springframework.transaction.TransactionException | org.springframework.dao.DataAccessException e) {
            throw new CopilotException(503, "AI_TOOLS_STORAGE_UNAVAILABLE", "AI 工具存储暂不可用，未确认保存成功，请稍后重试。");
        }
    }
}
