package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.repository.AccountRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthenticationService {
    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final String missingUserHash;

    public AuthenticationService(AccountRepository accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
        // Unknown users still execute the configured adaptive password verification.
        this.missingUserHash = passwords.encode(UUID.randomUUID().toString());
    }

    public AccountPrincipal register(String username, String password) {
        String normalized = normalizeUsername(username);
        Map<String, String> fields = new LinkedHashMap<>();
        if (normalized == null) {
            fields.put("username", "用户名须为 4–32 位英文字母、数字或下划线");
        }
        if (!validPassword(password)) {
            fields.put("password", "密码须为 12–128 个字符，空格会保留");
        }
        if (!fields.isEmpty()) {
            throw AccountException.invalidFields(fields);
        }
        accounts.requireAvailable();
        if (accounts.findByUsernameNormalized(normalized).isPresent()) {
            throw usernameTaken();
        }
        Instant now = Instant.now();
        AccountUser account = new AccountUser(
            UUID.randomUUID().toString(), normalized, normalized, passwords.encode(password),
            "STUDENT", "ACTIVE", 1, 1, now, now
        );
        try {
            // The unique database constraint, rather than the prior lookup, decides concurrent duplicates.
            accounts.insert(account);
        } catch (DuplicateKeyException duplicate) {
            throw usernameTaken();
        }
        return AccountPrincipal.from(account);
    }

    public AccountPrincipal authenticate(String username, String password) {
        String normalized = normalizeUsername(username);
        if (normalized == null || !validPassword(password)) {
            throw AccountException.invalidCredentials();
        }
        accounts.requireAvailable();
        AccountUser account = accounts.findByUsernameNormalized(normalized).orElse(null);
        String hash = account == null ? missingUserHash : account.passwordHash();
        boolean matches = hash != null && passwords.matches(password, hash);
        if (!matches || account == null) {
            throw AccountException.invalidCredentials();
        }
        // Reveal account restrictions only after credentials have been verified.
        switch (account.status()) {
            case "ACTIVE" -> { return AccountPrincipal.from(account); }
            case "DISABLED" -> throw new AccountException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用，请联系管理员");
            case "DELETING" -> throw new AccountException(HttpStatus.FORBIDDEN, "ACCOUNT_DELETING", "账号处于删除流程");
            default -> throw AccountException.invalidCredentials();
        }
    }

    @org.springframework.transaction.annotation.Transactional
    public void changePassword(String currentPassword, String newPassword) {
        var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof AccountPrincipal principal))
            throw AccountException.unauthenticated();
        if (!validPassword(currentPassword) || !validPassword(newPassword))
            throw AccountException.invalidFields(Map.of("password", "密码须为 12–128 个字符，空格会保留"));
        accounts.requireAvailable();
        var account = accounts.findByIdForUpdate(principal.userId()).orElseThrow(AccountException::unauthenticated);
        if (!"ACTIVE".equals(account.status()) || account.authVersion() != principal.authVersion() || !account.role().equals(principal.role()))
            throw new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED", "登录状态已变化，请重新登录");
        if (!passwords.matches(currentPassword, account.passwordHash()))
            throw new AccountException(HttpStatus.BAD_REQUEST, "CURRENT_PASSWORD_INCORRECT", "当前密码不正确，请检查后重试");
        if (currentPassword.equals(newPassword))
            throw new AccountException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED", "新密码须与当前密码不同");
        var now = Instant.now();
        if (accounts.updatePassword(account.userId(), passwords.encode(newPassword), account.rowVersion(), now) != 1)
            throw new AccountException(HttpStatus.CONFLICT, "ACCOUNT_CHANGED", "账号已更新，请重新登录后重试");
    }

    private static AccountException usernameTaken() {
        return new AccountException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "该用户名已被使用", Map.of("username", "该用户名已被使用"));
    }

    private static String normalizeUsername(String username) {
        if (username == null || username.length() > 256) {
            return null;
        }
        String trimmed = username.strip();
        return trimmed.matches("[A-Za-z0-9_]{4,32}") ? trimmed.toLowerCase(Locale.ROOT) : null;
    }

    private static boolean validPassword(String password) {
        if (password == null || password.length() > 256) {
            return false;
        }
        int length = password.codePointCount(0, password.length());
        if (length < 12 || length > 128) {
            return false;
        }
        // Reject unpaired UTF-16 surrogates instead of hashing their lossy UTF-8 replacement.
        for (int index = 0; index < password.length(); index++) {
            char character = password.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (++index >= password.length() || !Character.isLowSurrogate(password.charAt(index))) {
                    return false;
                }
            } else if (Character.isLowSurrogate(character)) {
                return false;
            }
        }
        return true;
    }
}
