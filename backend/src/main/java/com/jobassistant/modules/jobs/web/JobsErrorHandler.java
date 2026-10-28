package com.jobassistant.modules.jobs.web;

import com.jobassistant.modules.jobs.service.JobsException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import com.jobassistant.shared.error.ModuleNotReadyException;

@RestControllerAdvice(basePackageClasses = JobsBusinessController.class)
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
public class JobsErrorHandler {
    @ExceptionHandler(ModuleNotReadyException.class) public ResponseEntity<?> profileNotReady(ModuleNotReadyException e) {
        return ResponseEntity.status(503).body(ApiResponse.error("JOBS_PROFILE_NOT_READY", "个人经历服务尚未接入，暂时无法匹配或推荐；仍可浏览岗位、确认 JD 并保存目标"));
    }
    @ExceptionHandler(JobsException.class) public ResponseEntity<?> jobs(JobsException e) {
        return ResponseEntity.status(e.status()).body(ApiResponse.error(e.code(), e.getMessage()));
    }
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class}) public ResponseEntity<?> invalid(Exception e) {
        return ResponseEntity.badRequest().body(ApiResponse.error("JOBS_INVALID_INPUT", "输入格式或字段不合法，请检查后重试"));
    }
}
