package com.jobassistant.modules.profile.service;

import org.springframework.http.HttpStatus;

public class ProfileException extends com.jobassistant.shared.error.ModuleApiException {
    private final HttpStatus status;
    private final String code;
    public ProfileException(HttpStatus status, String code, String message) {
        super(status.value(), code, message); this.status = status; this.code = code;
    }
    public HttpStatus status() { return status; }
    public String code() { return code; }
    public static ProfileException conflict() {
        return new ProfileException(HttpStatus.CONFLICT, "PROFILE_CONFLICT", "资料已更新，请重新读取后再保存，避免覆盖新内容。");
    }
}
