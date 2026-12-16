package com.jobassistant.modules.resume.service;

public class ResumeException extends com.jobassistant.shared.error.ModuleApiException {
    public final int status;
    public final String code;
    public ResumeException(int status, String code, String message) { super(status, code, message); this.status = status; this.code = code; }
    public static ResumeException invalid(String message) { return new ResumeException(400, "RESUME_INVALID", message); }
    public static ResumeException confirming() { return new ResumeException(409, "RESUME_CONFIRMING", "这组修改正在确认，请稍后刷新采纳状态。"); }
    public static ResumeException missing() { return new ResumeException(404, "RESUME_NOT_FOUND", "简历或版本不存在。"); }
    public static ResumeException conflict() { return new ResumeException(409, "RESUME_STALE", "简历或事实已更新，请重新读取后操作。"); }
}
