package com.jobassistant.modules.account.deletion;

import com.jobassistant.shared.api.ApiResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackageClasses=DeletionController.class)
public class DeletionExceptionHandler {
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> validation(Exception ignored) {
        return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED","请求格式错误或包含不支持的字段"));
    }
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse<Void>> storage(DataAccessException ignored) {
        return ResponseEntity.status(503).body(ApiResponse.error("ACCOUNT_STORAGE_UNAVAILABLE","账号清理状态暂时不可用，请稍后重试"));
    }
}
