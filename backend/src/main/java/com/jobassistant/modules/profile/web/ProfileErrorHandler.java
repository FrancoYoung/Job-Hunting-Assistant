package com.jobassistant.modules.profile.web;

import com.jobassistant.modules.profile.service.ProfileException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.jobassistant.modules.profile.web")
public class ProfileErrorHandler {
    @ExceptionHandler(ProfileException.class)
    public ResponseEntity<ApiResponse<Void>> business(ProfileException error) {
        return ResponseEntity.status(error.status()).body(ApiResponse.error(error.code(), error.getMessage()));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception ignored) {
        return ResponseEntity.badRequest().body(ApiResponse.error("PROFILE_INVALID", "请求格式无效，请检查资料或重新读取后重试。"));
    }
}
