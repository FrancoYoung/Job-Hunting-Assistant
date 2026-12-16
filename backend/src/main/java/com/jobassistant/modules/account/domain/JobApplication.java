package com.jobassistant.modules.account.domain;

import java.time.Instant;

/** Private tracking data. Owner, creation key and fingerprint stay server-side. */
public record JobApplication(
    String id, String company, String position, String stage, Instant nextAt, String note,
    long version, Instant createdAt, Instant updatedAt
) {
    public record Details(String company, String position, String stage, Instant nextAt, String note) { }
}
