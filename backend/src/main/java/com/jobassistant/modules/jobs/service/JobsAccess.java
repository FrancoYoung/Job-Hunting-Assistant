package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.jobs.domain.JobModels.Entry;
import org.springframework.stereotype.Component;

/** Resolves identity exclusively through A's public API. No client userId or demo admin. */
@Component
public class JobsAccess {
    private final AccountApi accounts;
    public JobsAccess(AccountApi accounts) { this.accounts = accounts; }
    public boolean signedIn() {
        var actor = accounts.currentActor();
        return actor != null && "USER".equals(actor.kind());
    }
    public CurrentUser user() {
        var actor = accounts.currentActor();
        if (actor != null && "GUEST".equals(actor.kind()))
            throw new JobsException(403, "JOBS_LOGIN_REQUIRED", "请先登录；游客可以浏览岗位，私有 JD 和目标需要登录后保存");
        var user = actor != null ? actor.user() : null;
        if (user == null || user.userId() == null || user.userId().isBlank())
            throw new JobsException(401, "UNAUTHENTICATED", "请登录后继续");
        return user;
    }
    public String owner() { return user().userId(); }
    public void admin() {
        if (!"ADMIN".equals(user().role())) throw new JobsException(403, "FORBIDDEN", "需要管理员权限");
    }
    public void own(Entry entry) { if (!entry.owner().equals(owner())) throw JobsException.missing(); }
}
