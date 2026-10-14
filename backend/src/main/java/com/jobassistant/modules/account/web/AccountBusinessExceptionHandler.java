package com.jobassistant.modules.account.web;

import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.GuestRateLimitException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.Map;

/** AccountApi callers receive the same authentication errors as A's own endpoints. */
@RestControllerAdvice
public class AccountBusinessExceptionHandler {
    @ExceptionHandler(GuestRateLimitException.class)
    public ResponseEntity<ApiResponse<Object>> guestRateLimit(GuestRateLimitException error) {
        return ResponseEntity.status(error.status())
            .header(HttpHeaders.RETRY_AFTER, Long.toString(error.retryAfterSeconds()))
            .body(new ApiResponse<>(error.code(), error.getMessage(), Map.of("retryAfterSeconds", error.retryAfterSeconds())));
    }

    @ExceptionHandler(AccountException.class)
    public ResponseEntity<ApiResponse<Object>> account(AccountException error) {
        Object data = error.fieldErrors().isEmpty() ? null : Map.of("fieldErrors", error.fieldErrors());
        return ResponseEntity.status(error.status()).body(new ApiResponse<>(error.code(), error.getMessage(), data));
    }
}
