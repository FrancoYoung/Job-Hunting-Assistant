package com.jobassistant.modules.account.api;

/** Owner A. Consumers depend on this interface, never internal services. */
public interface AccountApi {
    CurrentUser currentUser();

    /** Trusted USER or GUEST identity. Never resolve it from HTTP userId/guestId fields. */
    CurrentActor currentActor();

    /** ownerKind/ownerId must come from the providing module's stored resource, not caller input. */
    void requireOwner(String ownerKind, String ownerId);
}
