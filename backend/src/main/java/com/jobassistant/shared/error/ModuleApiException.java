package com.jobassistant.shared.error;

/** Transport-safe failure shared by module APIs, without importing a provider's internal service. */
public class ModuleApiException extends RuntimeException {
    private final int httpStatus;
    private final String errorCode;
    public ModuleApiException(int httpStatus, String errorCode, String message) {
        super(message); this.httpStatus = httpStatus; this.errorCode = errorCode;
    }
    public int httpStatus() { return httpStatus; }
    public String errorCode() { return errorCode; }
}
