package com.jobassistant.modules.account.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.CurrentActor;
import com.jobassistant.modules.account.api.CurrentGuest;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.domain.GuestPrincipal;
import com.jobassistant.modules.account.repository.AccountRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/** Owner A: identity is read exclusively from the server security context. */
@Service
public class AccountService implements AccountApi {
    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public CurrentUser currentUser() {
        accounts.requireAvailable();
        return currentUserOptional().orElseThrow(AccountException::unauthenticated);
    }

    public Optional<CurrentUser> currentUserOptional() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
            && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            return Optional.of(principal.currentUser());
        }
        return Optional.empty();
    }

    @Override
    public CurrentActor currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            if (authentication.getPrincipal() instanceof AccountPrincipal principal) {
                return new CurrentActor("USER", principal.currentUser(), null);
            }
            if (authentication.getPrincipal() instanceof GuestPrincipal guest) {
                return new CurrentActor("GUEST", null, new CurrentGuest(guest.guestId(), guest.expiresAt()));
            }
        }
        throw AccountException.unauthenticated();
    }

    @Override
    public void requireOwner(String ownerKind, String ownerId) {
        CurrentActor actor = currentActor();
        String subjectId = "USER".equals(actor.kind()) ? actor.user().userId() : actor.guest().guestId();
        if (ownerId == null || !actor.kind().equals(ownerKind) || !subjectId.equals(ownerId)) {
            // Administrators have no exception for students' private documents or photos.
            throw new AccountException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "资源不存在或不属于当前身份");
        }
    }
}
