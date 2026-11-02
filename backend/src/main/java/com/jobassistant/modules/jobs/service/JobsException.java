package com.jobassistant.modules.jobs.service;

public class JobsException extends com.jobassistant.shared.error.ModuleApiException {
    private final int status;
    private final String code;
    public JobsException(int status, String code, String message) { super(status, code, message); this.status = status; this.code = code; }
    public int status() { return status; }
    public String code() { return code; }
    public static JobsException missing() { return new JobsException(404, "JOBS_NOT_FOUND", "记录不存在或不可访问"); }
    public static JobsException conflict() { return new JobsException(409, "JOBS_REVISION_CONFLICT", "记录已变化，请刷新后重试"); }
    public static JobsException invalid(String message) { return new JobsException(400, "JOBS_INVALID_INPUT", message); }
}
