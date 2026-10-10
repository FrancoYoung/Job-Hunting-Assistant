package com.jobassistant.shared.error;

import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(ModuleNotReadyException.class)
    public ResponseEntity<ApiResponse<Void>> notReady(ModuleNotReadyException e) {
        return ResponseEntity.status(501).body(ApiResponse.error("NOT_IMPLEMENTED", e.getMessage()));
    }
}
