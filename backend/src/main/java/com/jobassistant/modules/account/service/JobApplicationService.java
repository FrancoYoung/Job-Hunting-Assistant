package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.domain.JobApplication;
import com.jobassistant.modules.account.domain.JobApplication.Details;
import com.jobassistant.modules.account.repository.JobApplicationRepository;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class JobApplicationService {
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final ObjectProvider<JobApplicationRepository> stores;
    private final Clock clock;

    public JobApplicationService(AccountApi accounts, AccountWriteGuard guard,
                                 ObjectProvider<JobApplicationRepository> stores, Clock clock) {
        this.accounts = accounts;
        this.guard = guard;
        this.stores = stores;
        this.clock = clock;
    }

    private JobApplicationRepository store() {
        var repository = stores.getIfAvailable();
        if (repository == null) throw new ModuleNotReadyException("account application tracking");
        return repository;
    }

    public List<JobApplication> list() {
        return store().list(accounts.currentUser().userId());
    }

    @Transactional
    public JobApplication create(String requestId, Details details) {
        String owner = writableOwner();
        var repository = store();
        String hash = fingerprint(details);
        // The account lock serializes writes for this owner, including concurrent POST retries.
        var prior = repository.receipt(owner, requestId);
        if (prior.isPresent()) {
            if (!hash.equals(prior.get().requestHash())) {
                throw conflict("这次添加请求已处理或记录已删除，请刷新后重新添加。");
            }
            return repository.find(owner, prior.get().id()).orElseThrow(JobApplicationService::missing);
        }
        String id = UUID.randomUUID().toString();
        repository.insert(owner, id, requestId, hash, details, clock.millis());
        return repository.find(owner, id).orElseThrow(JobApplicationService::missing);
    }

    @Transactional
    public JobApplication update(String id, long version, Details details) {
        String owner = writableOwner();
        var repository = store();
        int count = repository.update(owner, id, version, details, clock.millis());
        verifyChange(repository, owner, id, count);
        return repository.find(owner, id).orElseThrow(JobApplicationService::missing);
    }

    @Transactional
    public void delete(String id, long version) {
        String owner = writableOwner();
        var repository = store();
        int count = repository.delete(owner, id, version, clock.millis());
        verifyChange(repository, owner, id, count);
    }

    private String writableOwner() {
        String owner = accounts.currentUser().userId();
        guard.requireActiveUserForWrite(owner);
        return owner;
    }

    private void verifyChange(JobApplicationRepository repository, String owner, String id, int count) {
        if (count == 1) return;
        if (repository.find(owner, id).isEmpty()) throw missing();
        throw conflict("投递记录已更新，请刷新后核对。");
    }

    private static AccountException missing() {
        return new AccountException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "找不到这条投递记录。");
    }

    private static AccountException conflict(String message) {
        return new AccountException(HttpStatus.CONFLICT, "REVISION_CONFLICT", message);
    }

    private static String fingerprint(Details details) {
        // NUL is rejected by input validation. The original body need not survive later edits.
        String canonical = String.join("\0", details.company(), details.position(), details.stage(),
            String.valueOf(details.nextAt()), details.note());
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }
}
