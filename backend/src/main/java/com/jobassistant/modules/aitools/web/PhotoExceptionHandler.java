package com.jobassistant.modules.aitools.web;

import com.jobassistant.modules.aitools.service.PhotoException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.io.IOException;

@RestControllerAdvice(assignableTypes = PhotoController.class)
public class PhotoExceptionHandler {
    @ExceptionHandler(PhotoException.class)
    public ResponseEntity<ApiResponse<Void>> photo(PhotoException e) {
        return ResponseEntity.status(e.status()).body(ApiResponse.error(e.code(), e.getMessage()));
    }
    @ExceptionHandler(IOException.class)
    public ResponseEntity<ApiResponse<Void>> storage(IOException e) {
        return ResponseEntity.status(500).body(ApiResponse.error("PHOTO_STORAGE_FAILED", "照片存储操作失败，请重试。"));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> invalidRequest(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ApiResponse.error("INVALID_OPTIONS", "照片参数格式不正确。"));
    }
}
