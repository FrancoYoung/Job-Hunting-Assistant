package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = ResumeController.class)
public class ResumeExceptionHandler {
    @ExceptionHandler(ResumeException.class)
    ResponseEntity<ApiResponse<Void>> handle(ResumeException e) {
        return ResponseEntity.status(e.status).body(ApiResponse.error(e.code, e.getMessage()));
    }
    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    ResponseEntity<ApiResponse<Void>> invalid(Exception ignored) {
        return ResponseEntity.badRequest().body(ApiResponse.error("RESUME_INVALID", "请求格式不正确，请检查简历内容和版本参数。"));
    }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<ApiResponse<Void>> unavailable(Exception ignored) {
        return ResponseEntity.status(503).body(ApiResponse.error("RESUME_STORAGE_UNAVAILABLE", "简历存储暂不可用，未确认保存成功，请稍后重试。"));
    }
}
