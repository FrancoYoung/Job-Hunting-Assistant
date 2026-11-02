package com.jobassistant.modules.aitools.service;

public class CopilotException extends com.jobassistant.shared.error.ModuleApiException {
    private final int status;
    private final String code;
    public CopilotException(int status, String code, String message) { super(status, code, message); this.status = status; this.code = code; }
    public int status() { return status; }
    public String code() { return code; }
}
