package com.jobassistant.modules.account.api;

import java.time.Instant;

/** Trusted server-side guest reference. HTTP identity responses do not expose the guest ID. */
public record CurrentGuest(String guestId, Instant expiresAt) { }
