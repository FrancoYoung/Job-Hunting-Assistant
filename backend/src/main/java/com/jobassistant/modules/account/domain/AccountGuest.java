package com.jobassistant.modules.account.domain;

import java.time.Instant;

/** Internal persisted guest identity. The bearer token itself is never stored or returned. */
public record AccountGuest(
    String guestId, String tokenHash, String status, Instant expiresAt,
    String boundUserId, long rowVersion, Instant createdAt
) {
    public boolean isActiveAt(Instant now) {
        return "ACTIVE".equals(status) && boundUserId == null && expiresAt.isAfter(now);
    }

    @Override public String toString() {
        return "AccountGuest[guestId=" + guestId + ", status=" + status + ", expiresAt=" + expiresAt + "]";
    }
}
