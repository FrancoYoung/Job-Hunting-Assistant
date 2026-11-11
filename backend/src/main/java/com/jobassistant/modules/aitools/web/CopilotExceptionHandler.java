package com.jobassistant.modules.aitools.web;

import com.jobassistant.modules.aitools.service.CopilotException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = {CopilotController.class, PhotoController.class, TranslationController.class})
public class CopilotExceptionHandler {
    @ExceptionHandler(CopilotException.class)
    public ResponseEntity<ApiResponse<Void>> copilot(CopilotException e) {
        return ResponseEntity.status(e.status()).body(ApiResponse.error(e.code(), e.getMessage()));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> malformed(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ApiResponse.error("INVALID_CONTEXT", "请求格式不正确，请检查简历与消息内容。"));
    }
}
