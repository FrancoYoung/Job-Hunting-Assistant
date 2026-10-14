package com.jobassistant.shared.error;

import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiResponse<Void>> missingRoute(Exception ignored) {
        return ResponseEntity.status(404).body(ApiResponse.error("RESOURCE_NOT_FOUND", "接口或资源不存在"));
    }
    @ExceptionHandler(ModuleNotReadyException.class)
    public ResponseEntity<ApiResponse<Void>> notReady(ModuleNotReadyException e) {
        return ResponseEntity.status(501).body(ApiResponse.error("NOT_IMPLEMENTED", e.getMessage()));
    }
}
