package com.jobassistant.modules.resume.service;

public final class ResumeException extends RuntimeException {
    private final int status;
    private final String code;
    public ResumeException(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    public int status() { return status; }
    public String code() { return code; }
    public static ResumeException missing() { return new ResumeException(404, "RESOURCE_NOT_FOUND", "资源不存在或不属于当前账号"); }
    public static ResumeException conflict() { return new ResumeException(409, "REVISION_CONFLICT", "内容已更新，请重新读取后再操作"); }
    public static ResumeException state() { return new ResumeException(409, "TASK_STATE_CONFLICT", "任务状态不允许此操作"); }
}
