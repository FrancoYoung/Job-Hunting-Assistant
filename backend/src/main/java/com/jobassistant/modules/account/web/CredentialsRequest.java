package com.jobassistant.modules.account.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;

/** Do not use a record: its generated toString would expose passwords to logs. */
public final class CredentialsRequest {
    private String username;
    private String password;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    @JsonAnySetter
    public void rejectUnknown(String ignoredName, Object ignoredValue) {
        throw new IllegalArgumentException("Unknown account request field");
    }

    @Override
    public String toString() { return "CredentialsRequest[redacted]"; }
}
