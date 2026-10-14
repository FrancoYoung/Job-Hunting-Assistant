package com.jobassistant.modules.account.domain;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Verified guest identity for one request; it is not a logged-in user or a login-session principal. */
public record GuestPrincipal(String guestId, Instant expiresAt) implements Serializable {
    private static final long serialVersionUID = 1L;

    public static GuestPrincipal from(AccountGuest guest) {
        return new GuestPrincipal(guest.guestId(), guest.expiresAt());
    }

    public List<GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_GUEST"));
    }
}
