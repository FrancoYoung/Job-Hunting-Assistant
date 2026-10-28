package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.profile.api.ProfileCleanupApi;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;

@Service
public class ProfileCleanupService implements ProfileCleanupApi {
    private final AccountApi accounts;
    private final ProfileRepository profiles;
    private final PdfOriginalRepository originals;
    private final AccountWriteGuard writes;
    public ProfileCleanupService(AccountApi accounts, ProfileRepository profiles, PdfOriginalRepository originals, AccountWriteGuard writes) {
        this.accounts = accounts; this.profiles = profiles; this.originals = originals; this.writes = writes;
    }
    @Override
    @Transactional
    public void cleanupForAccountDeletion(String userId) {
        var current = accounts.currentUser();
        if (current == null || current.userId() == null || current.userId().isBlank())
            throw new ProfileException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录。");
        if (userId == null || userId.isBlank())
            throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_INVALID", "待清理账号无效。");
        if (!current.userId().equals(userId))
            throw new ProfileException(HttpStatus.FORBIDDEN, "PROFILE_FORBIDDEN", "无权清理其他用户的资料。");
        // Ordinary self-clear requires ACTIVE. Account deletion uses the signed participant below.
        writes.requireActiveUserForWrite(userId);
        originals.deleteAll(userId);
        profiles.delete(userId);
    }
}
