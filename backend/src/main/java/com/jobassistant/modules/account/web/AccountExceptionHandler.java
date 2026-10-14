package com.jobassistant.modules.account.web;

import com.jobassistant.shared.api.ApiResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackageClasses = AccountController.class)
public class AccountExceptionHandler {
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> invalidQueryType(MethodArgumentTypeMismatchException ignored) {
        return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED", "页码或每页数量格式错误"));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse<Void>> storageUnavailable(DataAccessException ignored) {
        return ResponseEntity.status(503).body(ApiResponse.error(
            "ACCOUNT_STORAGE_UNAVAILABLE", "账号服务暂时不可用，请稍后重试"
        ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> invalidJson(HttpMessageNotReadableException ignored) {
        // Jackson's exception can contain request values; never return it or its cause.
        return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED", "请求格式错误或包含不支持的字段"));
    }
}
