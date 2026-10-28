package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.profile.api.ProfileOwner;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ProfileFileAccess {
    private final AccountApi accounts;
    private final AccountWriteGuard writes;
    private final ObjectProvider<ProfileContinuationService> continuations;
    public ProfileFileAccess(AccountApi accounts, AccountWriteGuard writes, ObjectProvider<ProfileContinuationService> continuations) {
        this.accounts = accounts; this.writes = writes; this.continuations = continuations;
    }
    private ProfileContinuationService guests() {
        var service = continuations.getIfAvailable();
        if (service == null) throw new ModuleNotReadyException("profile guest persistence (mysql required)");
        return service;
    }
    public ProfileOwner owner(boolean write) {
        var actor = accounts.currentActor();
        if (actor == null) throw new ProfileException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先建立游客空间或登录。");
        if ("USER".equals(actor.kind())) {
            String id = actor.user().userId();
            if (write) writes.requireActiveUserForWrite(id);
            return ProfileOwner.user(id);
        }
        if ("GUEST".equals(actor.kind())) {
            String id = actor.guest().guestId();
            if (write) {
                writes.requireActiveGuestForWrite(id);
                guests().requireWritableGuest(id, actor.guest().expiresAt());
            } else guests().requireReadableGuest(id);
            return ProfileOwner.guest(id);
        }
        throw new ProfileException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先建立游客空间或登录。");
    }
}
