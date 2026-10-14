package com.jobassistant.modules.account.api;

import java.time.Instant;

/** Minimal management view; it does not expose authentication secrets or student materials. */
public record AdminUserSummary(
    String userId, String username, String role, String status, Instant createdAt, long rowVersion
) { }
