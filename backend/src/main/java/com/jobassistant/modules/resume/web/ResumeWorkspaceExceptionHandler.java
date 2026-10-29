package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.shared.api.ApiResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/** Safe D-specific errors; A's authentication exceptions remain with A's global advice. */
@RestControllerAdvice(assignableTypes = {ResumeWorkspaceController.class, ResumeExportController.class, GenerationController.class, ResumeAiController.class, ResumePhotoController.class})
public class ResumeWorkspaceExceptionHandler extends RequestBodyAdviceAdapter {
    @Override
    public boolean supports(MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return parameter.getParameterType() == String.class;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input, MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        // Bound the stream before StringHttpMessageConverter materializes an arbitrary request body.
        byte[] body = input.getBody().readNBytes(ResumeWorkspaceController.MAX_BODY_BYTES + 1);
        if (body.length > ResumeWorkspaceController.MAX_BODY_BYTES)
            throw new ResumeException(413, "REQUEST_TOO_LARGE", "请求内容过大，请精简后重试");
        return new HttpInputMessage() {
            @Override public InputStream getBody() { return new ByteArrayInputStream(body); }
            @Override public HttpHeaders getHeaders() { return input.getHeaders(); }
        };
    }

    @ExceptionHandler(ResumeException.class)
    public ResponseEntity<ApiResponse<Void>> resume(ResumeException error) {
        return ResponseEntity.status(error.status()).body(ApiResponse.error(error.code(), error.getMessage()));
    }
    @ExceptionHandler(com.jobassistant.modules.resume.service.render.RenderException.class)
    public ResponseEntity<ApiResponse<Void>> photoResource(com.jobassistant.modules.resume.service.render.RenderException error){
        return ResponseEntity.status(503).body(ApiResponse.error(error.code(),"简历渲染资源不可用，已保存内容不受影响"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class, IllegalArgumentException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception ignored) {
        return ResponseEntity.badRequest().body(ApiResponse.error(
            "INVALID_CONTENT", "请求格式或字段不合法，请检查后重试"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<ApiResponse<Void>> storage(Exception ignored) {
        return ResponseEntity.status(503).body(ApiResponse.error(
            "STORAGE_UNAVAILABLE", "简历存储暂时不可用，未确认操作成功，请稍后重试"));
    }
}
