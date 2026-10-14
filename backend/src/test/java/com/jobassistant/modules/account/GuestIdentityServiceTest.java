package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.repository.UnavailableGuestRepository;
import com.jobassistant.modules.account.security.AccountGuestProperties;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.GuestIdentityService;
import com.jobassistant.shared.error.ModuleNotReadyException;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class GuestIdentityServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-11T01:23:45Z");
    private static final String TOKEN = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
    private GuestRepository guests;
    private AccountGuestProperties properties;
    private MutableClock clock;
    private GuestIdentityService service;

    @BeforeEach void setUp() {
        SecurityContextHolder.clearContext();
        guests = mock(GuestRepository.class);
        properties = new AccountGuestProperties();
        clock = new MutableClock(NOW);
        service = new GuestIdentityService(guests, properties, clock, true);
    }
    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void missingCookieDoesNotClaimAnIdentityOrReadStorage() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("guestId", "client_cannot_choose_an_owner");
        assertThat(service.getCurrentGuest(request)).isEmpty();
        assertThat(request.getSession(false)).isNull();
        verifyNoInteractions(guests);
    }

    @Test void creationUsesRandomBearerCookieAndStoresOnlyItsHash() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AccountGuest result = service.ensureGuest(request, response);
        ArgumentCaptor<AccountGuest> persisted = ArgumentCaptor.forClass(AccountGuest.class);
        verify(guests).insert(persisted.capture());
        String token = cookieValue(response);

        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
        assertThat(UUID.fromString(result.guestId()).toString()).isEqualTo(result.guestId());
        assertThat(persisted.getValue()).isEqualTo(result);
        assertThat(result.tokenHash()).isEqualTo(hash(token)).hasSize(64).isNotEqualTo(token);
        assertThat(result.status()).isEqualTo("ACTIVE");
        assertThat(result.boundUserId()).isNull();
        assertThat(result.rowVersion()).isEqualTo(1);
        assertThat(result.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        assertThat(result.toString()).doesNotContain(token, result.tokenHash());
        assertThat(request.getSession(false)).isNull();
        assertThat(service.getCurrentGuest(request)).contains(result);
        verify(guests, never()).findByTokenHash(anyString());
        assertThat(response.getHeader("Set-Cookie"))
            .contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/", "Max-Age=604800").doesNotContain("Domain=");
    }

    @Test void validBearerReusesTheSameIdentityWithoutExtendingItsExpiry() throws Exception {
        AccountGuest original = guest("ACTIVE", NOW.plus(Duration.ofDays(2)), null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(original));
        MockHttpServletRequest request = withCookie(TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(service.getCurrentGuest(request)).contains(original);
        assertThat(service.ensureGuest(request, response)).isEqualTo(original);
        assertThat(service.getCurrentGuest(request)).contains(original);
        assertThat(response.getHeader("Set-Cookie")).isNull();
        verify(guests, times(1)).findByTokenHash(hash(TOKEN));
        verify(guests, never()).insert(any());
    }

    @Test void expiredBearerCannotReadOldSpaceAndExplicitCreationGetsANewOwner() throws Exception {
        AccountGuest expired = guest("ACTIVE", NOW, null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(expired));
        MockHttpServletRequest request = withCookie(TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(service.getCurrentGuest(request)).isEmpty();
        AccountGuest replacement = service.ensureGuest(request, response);
        assertThat(replacement.guestId()).isNotEqualTo(expired.guestId());
        assertThat(replacement.tokenHash()).isNotEqualTo(expired.tokenHash());
        assertThat(cookieValue(response)).isNotEqualTo(TOKEN);
        assertThat(replacement.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        verify(guests).insert(replacement);
    }

    @Test void boundOrRevokedBearerNeverEstablishesAnonymousOwnership() throws Exception {
        when(guests.findByTokenHash(hash(TOKEN)))
            .thenReturn(Optional.of(guest("BOUND", NOW.plusSeconds(60), "user_demo_1")))
            .thenReturn(Optional.of(guest("REVOKED", NOW.plusSeconds(60), null)));
        assertThat(service.getCurrentGuest(withCookie(TOKEN))).isEmpty();
        assertThat(service.getCurrentGuest(withCookie(TOKEN))).isEmpty();
    }

    @Test void unknownBearerDoesNotTrustAClientSuppliedGuestId() throws Exception {
        MockHttpServletRequest request = withCookie(TOKEN);
        request.setParameter("guestId", "another_guest_space");
        assertThat(service.getCurrentGuest(request)).isEmpty();
        verify(guests).findByTokenHash(hash(TOKEN));
        verify(guests, never()).findById(anyString());
    }

    @Test void malformedAndDuplicateCookiesAreRejectedBeforeDatabaseLookup() {
        for (String token : new String[] { "guest_demo_id", "a".repeat(42), "a".repeat(44), "a".repeat(43), TOKEN + "=" }) {
            assertThat(service.getCurrentGuest(withCookie(token))).isEmpty();
        }
        MockHttpServletRequest duplicate = new MockHttpServletRequest();
        duplicate.setCookies(new Cookie(GuestIdentityService.COOKIE_NAME, TOKEN), new Cookie(GuestIdentityService.COOKIE_NAME, TOKEN));
        assertThat(service.getCurrentGuest(duplicate)).isEmpty();
        verifyNoInteractions(guests);
    }

    @Test void storageLookupFailureIsUnavailableRatherThanAnonymous() {
        when(guests.findByTokenHash(anyString())).thenThrow(new DataAccessResourceFailureException("private storage details"));
        assertThatThrownBy(() -> service.getCurrentGuest(withCookie(TOKEN)))
            .isInstanceOf(AccountException.class).satisfies(error -> {
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                assertThat(((AccountException) error).code()).isEqualTo("ACCOUNT_STORAGE_UNAVAILABLE");
                assertThat(error.getMessage()).doesNotContain("private storage details");
            });
    }

    @Test void failedPersistenceDoesNotIssueAnUnbackedBearerCookie() {
        doThrow(new DataAccessResourceFailureException("private insert details")).when(guests).insert(any());
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> service.ensureGuest(request, response))
            .isInstanceOf(AccountException.class).satisfies(error -> {
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                assertThat(error.getMessage()).doesNotContain("private insert details");
            });
        assertThat(response.getHeader("Set-Cookie")).isNull();
        assertThat(service.getCurrentGuest(request)).isEmpty();
    }

    @Test void localProfileCannotInventAGuestWithOrWithoutAPresentedCookie() {
        GuestIdentityService local = new GuestIdentityService(new UnavailableGuestRepository(), properties, clock, false);
        assertThat(local.getCurrentGuest(new MockHttpServletRequest())).isEmpty();
        assertThatThrownBy(() -> local.getCurrentGuest(withCookie(TOKEN))).isInstanceOf(ModuleNotReadyException.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> local.ensureGuest(new MockHttpServletRequest(), response)).isInstanceOf(ModuleNotReadyException.class);
        assertThat(response.getHeader("Set-Cookie")).isNull();
    }

    @Test void creationLimitDoesNotBlockReuseAndResetsForTheNextHour() throws Exception {
        properties.setMaxCreationsPerHour(2);
        service.ensureGuest(new MockHttpServletRequest(), new MockHttpServletResponse());
        service.ensureGuest(new MockHttpServletRequest(), new MockHttpServletResponse());
        MockHttpServletResponse limited = new MockHttpServletResponse();
        assertThatThrownBy(() -> service.ensureGuest(new MockHttpServletRequest(), limited))
            .isInstanceOf(AccountException.class).satisfies(error -> {
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                assertThat(((AccountException) error).code()).isEqualTo("RATE_LIMITED");
            });
        assertThat(Long.parseLong(limited.getHeader("Retry-After"))).isBetween(1L, 3600L);

        AccountGuest existing = guest("ACTIVE", NOW.plus(Duration.ofDays(1)), null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(existing));
        assertThat(service.ensureGuest(withCookie(TOKEN), new MockHttpServletResponse())).isEqualTo(existing);
        clock.advance(Duration.ofHours(1));
        service.ensureGuest(new MockHttpServletRequest(), new MockHttpServletResponse());
        verify(guests, times(3)).insert(any());
    }

    @Test void explicitClearUsesTheSameCookieScopeAndSecurityAttributes() {
        MockHttpServletResponse secure = new MockHttpServletResponse();
        service.clearGuestCookie(secure);
        assertThat(secure.getHeader("Set-Cookie"))
            .startsWith("JHA_GUEST=;").contains("Max-Age=0", "Path=/", "HttpOnly", "Secure", "SameSite=Lax")
            .doesNotContain("Domain=");
        GuestIdentityService development = new GuestIdentityService(guests, properties, clock, false);
        MockHttpServletResponse plain = new MockHttpServletResponse();
        development.clearGuestCookie(plain);
        assertThat(plain.getHeader("Set-Cookie")).contains("HttpOnly", "SameSite=Lax").doesNotContain("Secure");
    }

    @Test void loggedInUserCannotCreateAnExtraAnonymousSpaceButCanKeepExistingGuestForLaterBinding() throws Exception {
        AccountPrincipal user = new AccountPrincipal("user_demo_1", "student_one", "STUDENT", "ACTIVE", 1);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(user, null, user.authorities()));
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> service.ensureGuest(new MockHttpServletRequest(), response))
            .isInstanceOf(AccountException.class).satisfies(error -> {
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(((AccountException) error).code()).isEqualTo("ACCOUNT_ALREADY_AUTHENTICATED");
            });
        assertThat(response.getHeader("Set-Cookie")).isNull();
        AccountGuest existing = guest("ACTIVE", NOW.plusSeconds(60), null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(existing));
        assertThat(service.ensureGuest(withCookie(TOKEN), new MockHttpServletResponse())).isEqualTo(existing);
        verify(guests, never()).insert(any());
    }

    @Test void logoutRevokesThePersistedBearerBeforeClearingItsCookie() throws Exception {
        AccountGuest active = guest("ACTIVE", NOW.plusSeconds(60), null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(active));
        when(guests.revokeActive(active.guestId(), active.rowVersion())).thenReturn(true);
        MockHttpServletRequest request = withCookie(TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.revokeCurrentGuest(request, response);
        verify(guests).revokeActive(active.guestId(), active.rowVersion());
        assertThat(response.getHeader("Set-Cookie")).contains("JHA_GUEST=;", "Max-Age=0");
        assertThat(service.getCurrentGuest(request)).isEmpty();
    }

    @Test void failedLogoutRevocationPreservesTheCookieForRetry() throws Exception {
        AccountGuest active = guest("ACTIVE", NOW.plusSeconds(60), null);
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(active));
        when(guests.revokeActive(active.guestId(), active.rowVersion()))
            .thenThrow(new DataAccessResourceFailureException("private revoke details"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> service.revokeCurrentGuest(withCookie(TOKEN), response))
            .isInstanceOf(AccountException.class).satisfies(error -> {
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                assertThat(error.getMessage()).doesNotContain("private revoke details");
            });
        assertThat(response.getHeader("Set-Cookie")).isNull();
    }

    @Test void revocationRetriesAChangedActiveVersionAndDoesNotTouchAnAlreadyBoundSpace() throws Exception {
        AccountGuest first = guest("ACTIVE", NOW.plusSeconds(60), null);
        AccountGuest updated = new AccountGuest(first.guestId(), first.tokenHash(), "ACTIVE", first.expiresAt(), null, 2, first.createdAt());
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(first));
        when(guests.findById(first.guestId())).thenReturn(Optional.of(updated));
        when(guests.revokeActive(first.guestId(), 2)).thenReturn(true);
        service.revokeCurrentGuest(withCookie(TOKEN), new MockHttpServletResponse());
        verify(guests).revokeActive(first.guestId(), 1);
        verify(guests).revokeActive(first.guestId(), 2);

        reset(guests);
        AccountGuest bound = guest("BOUND", NOW.plusSeconds(60), "user_demo_1");
        when(guests.findByTokenHash(hash(TOKEN))).thenReturn(Optional.of(bound));
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.revokeCurrentGuest(withCookie(TOKEN), response);
        verify(guests, never()).revokeActive(anyString(), anyLong());
        assertThat(response.getHeader("Set-Cookie")).contains("Max-Age=0");
    }

    private static MockHttpServletRequest withCookie(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(GuestIdentityService.COOKIE_NAME, token));
        return request;
    }
    private static AccountGuest guest(String status, Instant expiresAt, String boundUserId) throws Exception {
        return new AccountGuest(UUID.randomUUID().toString(), hash(TOKEN), status, expiresAt, boundUserId, 1, NOW.minusSeconds(30));
    }
    private static String cookieValue(MockHttpServletResponse response) {
        return response.getHeader("Set-Cookie").split(";", 2)[0].substring(GuestIdentityService.COOKIE_NAME.length() + 1);
    }
    private static String hash(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
    }
    private static final class MutableClock extends Clock {
        private Instant instant;
        MutableClock(Instant instant) { this.instant = instant; }
        void advance(Duration duration) { instant = instant.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
