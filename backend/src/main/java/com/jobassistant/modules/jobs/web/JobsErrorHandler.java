package com.jobassistant.modules.jobs.web;

import com.jobassistant.modules.jobs.service.JobsException;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice(basePackageClasses = JobsBusinessController.class)
public class JobsErrorHandler {
    @ExceptionHandler(JobsException.class) public ResponseEntity<?> jobs(JobsException e) {
        return ResponseEntity.status(e.status()).body(ApiResponse.error(e.code(), e.getMessage()));
    }
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class}) public ResponseEntity<?> invalid(Exception e) {
        return ResponseEntity.badRequest().body(ApiResponse.error("JOBS_INVALID_INPUT", "输入格式或字段不合法，请检查后重试"));
    }
}
