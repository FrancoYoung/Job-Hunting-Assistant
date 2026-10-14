package com.jobassistant.modules.account.service;

import org.springframework.http.HttpStatus;
import java.util.Map;

/** Only safe, user-facing descriptions belong in these errors. */
public class AccountException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String, String> fieldErrors;

    public AccountException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public AccountException(HttpStatus status, String code, String message, Map<String, String> fieldErrors) {
        super(message);
        this.status = status;
        this.code = code;
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String, String> fieldErrors() { return fieldErrors; }

    public static AccountException invalidCredentials() {
        return new AccountException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误");
    }

    public static AccountException unauthenticated() {
        return new AccountException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请登录后继续");
    }

    public static AccountException invalidFields(Map<String, String> fieldErrors) {
        return new AccountException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请检查填写内容", fieldErrors);
    }
}
