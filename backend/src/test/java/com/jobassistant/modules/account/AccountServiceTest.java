package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.AccountService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class AccountServiceTest {
    private final AccountService service = new AccountService(mock(AccountRepository.class));

    @AfterEach void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test void anonymousUserHasNoTrustedCurrentUser() {
        assertThat(service.currentUserOptional()).isEmpty();
        assertThatThrownBy(service::currentUser).isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("UNAUTHENTICATED"));
    }

    @Test void arbitraryAuthenticatedPrincipalDoesNotBecomeAccountIdentity() {
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated("client_controlled_username", null, java.util.List.of())
        );
        assertThat(service.currentUserOptional()).isEmpty();
    }

    @Test void authenticatedServerPrincipalProvidesExistingCrossModuleContract() {
        AccountPrincipal principal = new AccountPrincipal("user_demo_1", "student_one", "STUDENT", "ACTIVE", 1);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities())
        );
        assertThat(service.currentUser()).isEqualTo(principal.currentUser());
    }
}
