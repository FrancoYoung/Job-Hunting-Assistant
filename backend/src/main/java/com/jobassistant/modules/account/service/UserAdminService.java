package com.jobassistant.modules.account.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.AdminUserPage;
import com.jobassistant.modules.account.api.AdminUserSummary;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.repository.AccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Owner A: list/status operations expose only account metadata; deletion is handled by the deletion package. */
@Service
public class UserAdminService {
    private static final Set<String> STATUSES = Set.of("ACTIVE", "DISABLED", "DELETING", "DELETED");
    private final AccountApi identities;
    private final AccountRepository accounts;
    private final Clock clock;

    public UserAdminService(AccountApi identities, AccountRepository accounts, Clock clock) {
        this.identities = identities; this.accounts = accounts; this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminUserPage list(String query, String status, int page, int size) {
        requireAdministrator();
        String normalizedQuery = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        String selectedStatus = status == null ? "" : status;
        if (!normalizedQuery.matches("[a-z0-9_]{0,32}")) {
            throw AccountException.invalidFields(Map.of("query", "按用户名查询，最多 32 位英文字母、数字或下划线"));
        }
        if (!selectedStatus.isEmpty() && !STATUSES.contains(selectedStatus)) {
            throw AccountException.invalidFields(Map.of("status", "账号状态无效"));
        }
        if (page < 1 || page > 1_000_000 || size < 1 || size > 100) {
            throw AccountException.invalidFields(Map.of("page", "页码须大于 0，且每页 1–100 条"));
        }
        long total = accounts.countUsers(normalizedQuery, selectedStatus);
        var items = accounts.listUsers(normalizedQuery, selectedStatus, (long) (page - 1) * size, size);
        return new AdminUserPage(items, page, size, total);
    }

    @Transactional
    public AdminUserSummary changeStatus(String userId, String status, Long expectedVersion) {
        CurrentUser actor = requireAdministrator();
        if (!("ACTIVE".equals(status) || "DISABLED".equals(status))) {
            throw AccountException.invalidFields(Map.of("status", "仅允许启用或禁用账号"));
        }
        if (expectedVersion == null || expectedVersion < 1) {
            throw AccountException.invalidFields(Map.of("expectedVersion", "请提供当前账号版本"));
        }
        if (actor.userId().equals(userId)) {
            throw forbidden();
        }
        AccountUser target = accounts.findByIdForUpdate(userId).orElseThrow(() -> new AccountException(
            HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "账号不存在"
        ));
        if (!"STUDENT".equals(target.role())) {
            throw forbidden();
        }
        if (target.rowVersion() != expectedVersion) {
            throw revisionConflict();
        }
        if (!("ACTIVE".equals(target.status()) || "DISABLED".equals(target.status()))) {
            throw new AccountException(HttpStatus.CONFLICT, "ACCOUNT_STATE_CONFLICT", "该账号处于删除流程或已删除，不能修改状态");
        }
        // A repeated write with the current version is idempotent and must not revoke sessions again.
        if (target.status().equals(status)) {
            return target.adminSummary();
        }
        Instant now = clock.instant();
        if (accounts.updateStatus(userId, status, expectedVersion, now) != 1) {
            throw revisionConflict();
        }
        accounts.appendAudit(actor.userId(), "DISABLED".equals(status) ? "DISABLE_USER" : "ENABLE_USER",
            userId, now, UUID.randomUUID().toString());
        return new AdminUserSummary(target.userId(), target.username(), target.role(), status,
            target.createdAt(), target.rowVersion() + 1);
    }

    private CurrentUser requireAdministrator() {
        CurrentUser actor = identities.currentUser();
        if (!"ADMIN".equals(actor.role())) {
            throw forbidden();
        }
        accounts.requireAvailable();
        return actor;
    }

    private static AccountException forbidden() {
        return new AccountException(HttpStatus.FORBIDDEN, "FORBIDDEN", "当前账号无权执行此操作");
    }

    private static AccountException revisionConflict() {
        return new AccountException(HttpStatus.CONFLICT, "REVISION_CONFLICT", "账号已更新，请刷新后重试");
    }
}
