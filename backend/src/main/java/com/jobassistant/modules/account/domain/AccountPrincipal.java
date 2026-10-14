package com.jobassistant.modules.account.domain;

import com.jobassistant.modules.account.api.CurrentUser;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.io.Serializable;
import java.security.Principal;
import java.util.List;

/** Session identity contains no password, password hash, or mutable client input. */
public record AccountPrincipal(
    String userId, String username, String role, String status, long authVersion
) implements Serializable, Principal {
    private static final long serialVersionUID = 1L;

    public static AccountPrincipal from(AccountUser user) {
        return new AccountPrincipal(user.userId(), user.username(), user.role(), user.status(), user.authVersion());
    }

    public CurrentUser currentUser() {
        return new CurrentUser(userId, username, role);
    }

    @Override
    public String getName() {
        return username;
    }

    public List<GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
