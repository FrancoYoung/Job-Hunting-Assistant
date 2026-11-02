package com.jobassistant.modules.account.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;

/** Never expose credentials in a generated record toString. */
public final class PasswordChangeRequest {
    private String currentPassword;
    private String newPassword;
    public String getCurrentPassword() { return currentPassword; }
    public void setCurrentPassword(String value) { currentPassword = value; }
    public String getNewPassword() { return newPassword; }
    public void setNewPassword(String value) { newPassword = value; }
    @JsonAnySetter public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unknown password change field"); }
    @Override public String toString() { return "PasswordChangeRequest[redacted]"; }
}
