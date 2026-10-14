package com.jobassistant.modules.account.api;

import java.util.Objects;

/** Public cross-module identity. Guests have a distinct owner ID and never impersonate a user. */
public record CurrentActor(String kind, CurrentUser user, CurrentGuest guest) {
    public CurrentActor {
        Objects.requireNonNull(kind, "kind");
        boolean valid = switch (kind) {
            case "ANONYMOUS" -> user == null && guest == null;
            case "USER" -> user != null && guest == null;
            case "GUEST" -> user == null && guest != null;
            default -> false;
        };
        if (!valid) throw new IllegalArgumentException("Inconsistent current actor");
    }

    public static CurrentActor anonymous() { return new CurrentActor("ANONYMOUS", null, null); }
    public static CurrentActor forUser(CurrentUser user) { return new CurrentActor("USER", user, null); }
    public static CurrentActor forGuest(CurrentGuest guest) { return new CurrentActor("GUEST", null, guest); }
}
