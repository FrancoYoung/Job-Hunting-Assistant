package com.jobassistant.modules.account.service;

import org.springframework.http.HttpStatus;

/** Carries safe retry metadata for the shared account error response. */
public class GuestRateLimitException extends AccountException {
    private final long retryAfterSeconds;
    public GuestRateLimitException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "游客空间创建过于频繁，请稍后重试");
        this.retryAfterSeconds = retryAfterSeconds;
    }
    public long retryAfterSeconds() { return retryAfterSeconds; }
}
