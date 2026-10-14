package com.jobassistant.modules.account.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;

public final class EmptyAccountRequest {
    @JsonAnySetter
    public void rejectUnknown(String ignoredName, Object ignoredValue) {
        throw new IllegalArgumentException("Unknown account request field");
    }
}
