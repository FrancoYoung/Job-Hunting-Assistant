package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.domain.GuestPrincipal;
import com.jobassistant.modules.account.security.AccountSecurityResponses;
import com.jobassistant.modules.account.security.GuestIdentityFilter;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.GuestIdentityService;
import com.jobassistant.modules.account.service.AccountService;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GuestIdentityFilterTest {
    private GuestIdentityService identities;
    private GuestIdentityFilter filter;
    private final AccountGuest guest = new AccountGuest("guest_demo_1", "a".repeat(64), "ACTIVE",
        Instant.parse("2026-10-18T00:00:00Z"), null, 1, Instant.parse("2026-10-11T00:00:00Z"));

    @BeforeEach void setUp() {
        SecurityContextHolder.clearContext();
        identities = mock(GuestIdentityService.class);
        filter = new GuestIdentityFilter(identities, new AccountSecurityResponses(JsonMapper.builder().build()));
    }
    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void verifiedGuestIsAuthenticatedOnlyDuringTheRequestAndNotSavedToTheCsrfSession() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/account/me");
        var csrfSession = request.getSession();
        when(identities.getCurrentGuest(request)).thenReturn(Optional.of(guest));
        AtomicReference<Authentication> observed = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            observed.set(SecurityContextHolder.getContext().getAuthentication());
            assertThat(req.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
            assertThatThrownBy(() -> new AccountService(mock(AccountRepository.class)).currentUser())
                .isInstanceOf(AccountException.class)
                .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("UNAUTHENTICATED"));
        });
        assertThat(observed.get().getPrincipal()).isEqualTo(GuestPrincipal.from(guest));
        assertThat(observed.get().getAuthorities()).extracting("authority").containsExactly("ROLE_GUEST");
        assertThat(observed.get().getCredentials()).isNull();
        assertThat(csrfSession.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test void validUserIdentityTakesPriorityWithoutAnUnrelatedGuestLookup() throws Exception {
        AccountPrincipal user = new AccountPrincipal("user_demo_1", "student_one", "STUDENT", "ACTIVE", 1);
        Authentication login = UsernamePasswordAuthenticationToken.authenticated(user, null, user.authorities());
        SecurityContextHolder.getContext().setAuthentication(login);
        AtomicReference<Authentication> observed = new AtomicReference<>();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/profile/facts"), new MockHttpServletResponse(),
            (req, res) -> observed.set(SecurityContextHolder.getContext().getAuthentication()));
        assertThat(observed.get()).isSameAs(login);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(login);
        verifyNoInteractions(identities);
    }

    @Test void invalidBearerCannotReuseAPreviouslyInstalledGuestPrincipal() throws Exception {
        GuestPrincipal stale = GuestPrincipal.from(guest);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(stale, null, stale.authorities()));
        when(identities.getCurrentGuest(any())).thenReturn(Optional.empty());
        AtomicReference<Authentication> observed = new AtomicReference<>();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/profile/facts"), new MockHttpServletResponse(),
            (req, res) -> observed.set(SecurityContextHolder.getContext().getAuthentication()));
        assertThat(observed.get()).isNull();
    }

    @Test void storageFailureStopsTheRequestRatherThanPresentingAnAnonymousIdentity() throws Exception {
        when(identities.getCurrentGuest(any())).thenThrow(new AccountException(
            HttpStatus.SERVICE_UNAVAILABLE, "ACCOUNT_STORAGE_UNAVAILABLE", "游客身份服务暂时不可用"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/account/me"), response,
            (req, res) -> fail("Unavailable identity storage must stop the request"));
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("ACCOUNT_STORAGE_UNAVAILABLE").doesNotContain("ANONYMOUS");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test void localMissingStorageIsReportedAsNotImplemented() throws Exception {
        when(identities.getCurrentGuest(any())).thenThrow(new ModuleNotReadyException("guest identity persistence"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/account/me"), response,
            (req, res) -> fail("Unimplemented guest identity must stop the request"));
        assertThat(response.getStatus()).isEqualTo(501);
        assertThat(response.getContentAsString()).contains("NOT_IMPLEMENTED");
    }

    @Test void contextPathFallbackStillResolvesApiIdentity() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/api/account/me");
        request.setContextPath("/app");
        when(identities.getCurrentGuest(request)).thenReturn(Optional.of(guest));
        AtomicReference<Object> observed = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(),
            (req, res) -> observed.set(SecurityContextHolder.getContext().getAuthentication().getPrincipal()));
        assertThat(observed.get()).isEqualTo(GuestPrincipal.from(guest));
    }

    @Test void diagnosticsAndAuthEntryPointsDoNotDependOnGuestStorage() throws Exception {
        for (String path : new String[] { "/api/health", "/api/account/status", "/api/profile/status", "/api/jobs/status",
            "/api/resume/status", "/api/ai-tools/status", "/api/account/csrf", "/api/account/login", "/api/account/register",
            "/api/account/logout", "/account" }) {
            filter.doFilter(new MockHttpServletRequest("POST", path), new MockHttpServletResponse(), (req, res) -> { });
        }
        verifyNoInteractions(identities);
    }
}
