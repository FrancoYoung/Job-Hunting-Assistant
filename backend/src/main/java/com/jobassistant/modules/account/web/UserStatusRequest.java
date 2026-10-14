package com.jobassistant.modules.account.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import tools.jackson.databind.JsonNode;

public final class UserStatusRequest {
    private String status;
    private Long expectedVersion;
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getExpectedVersion() { return expectedVersion; }
    @JsonSetter("expectedVersion")
    public void readExpectedVersion(JsonNode value) {
        if (value == null || value.isNull()) { expectedVersion = null; return; }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException("Account version must be an integer");
        }
        expectedVersion = value.asLong();
    }
    @JsonAnySetter
    public void rejectUnknown(String ignoredName, Object ignoredValue) {
        throw new IllegalArgumentException("Unknown account management request field");
    }
}
