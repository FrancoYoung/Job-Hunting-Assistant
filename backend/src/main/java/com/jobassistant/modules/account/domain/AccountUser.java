package com.jobassistant.modules.account.domain;

import java.time.Instant;
import com.jobassistant.modules.account.api.AdminUserSummary;

/** Internal persistent account. Never return it from a public API. */
public record AccountUser(
    String userId,
    String username,
    String usernameNormalized,
    String passwordHash,
    String role,
    String status,
    long authVersion,
    long rowVersion,
    Instant createdAt,
    Instant updatedAt
) {
    public AdminUserSummary adminSummary() {
        return new AdminUserSummary(userId, username == null ? "" : username, role, status, createdAt, rowVersion);
    }

    @Override
    public String toString() {
        return "AccountUser[userId=" + userId + ", role=" + role + ", status=" + status + "]";
    }
}
