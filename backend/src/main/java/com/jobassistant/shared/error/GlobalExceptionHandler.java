package com.jobassistant.shared.error;

import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.ServletException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalExceptionHandler {
    @ExceptionHandler(ModuleApiException.class)
    public ResponseEntity<ApiResponse<Void>> moduleApi(ModuleApiException e) {
        return ResponseEntity.status(e.httpStatus()).body(ApiResponse.error(e.errorCode(), e.getMessage()));
    }
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiResponse<Void>> missingRoute(Exception ignored) {
        return ResponseEntity.status(404).body(ApiResponse.error("RESOURCE_NOT_FOUND", "接口或资源不存在"));
    }
    @ExceptionHandler(ModuleNotReadyException.class)
    public ResponseEntity<ApiResponse<Void>> notReady(ModuleNotReadyException e) {
        return ResponseEntity.status(501).body(ApiResponse.error("NOT_IMPLEMENTED", e.getMessage()));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> fallback(Exception e) throws Exception {
        if (e instanceof ErrorResponse || e instanceof ServletException || e instanceof HttpMessageConversionException
                || e instanceof TypeMismatchException || e instanceof BindException) throw e;
        return ResponseEntity.status(500).body(ApiResponse.error("INTERNAL_ERROR", "服务暂时出现异常，请稍后重试"));
    }
}
