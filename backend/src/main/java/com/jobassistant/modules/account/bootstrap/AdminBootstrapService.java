package com.jobassistant.modules.account.bootstrap;

import com.jobassistant.modules.account.api.AdminUserSummary;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.AuthenticationService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.UUID;

/** Available only in the non-web initialization process; never performs promotion of an existing user. */
@Service
@Profile("account-admin-bootstrap")
public class AdminBootstrapService {
    private final AccountRepository accounts;
    private final AuthenticationService authentication;
    private final Clock clock;
    public AdminBootstrapService(AccountRepository accounts, AuthenticationService authentication, Clock clock) {
        this.accounts = accounts; this.authentication = authentication; this.clock = clock;
    }

    @Transactional
    public AdminUserSummary initialize(String username, String password) {
        accounts.requireAvailable();
        accounts.lockAdministratorBootstrap();
        if (accounts.countAdministrators() != 0) {
            throw new AccountException(HttpStatus.CONFLICT, "BOOTSTRAP_NOT_ALLOWED", "已有管理员，拒绝重复初始化");
        }
        // This validates/hashes credentials and rejects any existing normalized username.
        // Its repository insertion joins this transaction and remains invisible until promotion commits.
        var created = authentication.register(username, password);
        if (accounts.promoteBootstrapAdministrator(created.userId()) != 1) {
            throw new AccountException(HttpStatus.CONFLICT, "BOOTSTRAP_NOT_ALLOWED", "管理员初始化冲突");
        }
        accounts.appendAudit(null, "BOOTSTRAP_ADMIN", created.userId(), clock.instant(), UUID.randomUUID().toString());
        return accounts.findById(created.userId()).orElseThrow().adminSummary();
    }
}
