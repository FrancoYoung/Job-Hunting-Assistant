package com.jobassistant.modules.account.continuation.web;

import com.jobassistant.modules.account.continuation.service.ContinuationHttpException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackageClasses=ContinuationController.class)
public class ContinuationExceptionHandler {
    @ExceptionHandler(ContinuationHttpException.class) public ResponseEntity<ApiResponse<Object>> continuation(ContinuationHttpException error) {
        return ResponseEntity.status(error.status()).body(new ApiResponse<>(error.code(),error.getMessage(),error.data()));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ApiResponse<Void>> invalidBody(HttpMessageNotReadableException ignored) { return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED","请求格式错误或包含不支持的字段")); }
    @ExceptionHandler(DataAccessException.class) public ResponseEntity<ApiResponse<Void>> storage(DataAccessException ignored) { return ResponseEntity.status(503).body(ApiResponse.error("ACCOUNT_STORAGE_UNAVAILABLE","账号接续服务暂时不可用")); }
}
