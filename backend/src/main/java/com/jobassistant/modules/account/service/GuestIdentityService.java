package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.security.AccountGuestProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class GuestIdentityService {
    public static final String COOKIE_NAME = "JHA_GUEST";
    private static final String REQUEST_GUEST = GuestIdentityService.class.getName() + ".verifiedGuest";
    private static final int MAX_RATE_SOURCES = 10000;
    private final GuestRepository guests;
    private final AccountGuestProperties properties;
    private final Clock clock;
    private final boolean secureCookie;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, CreationWindow> creationWindows = new HashMap<>();

    public GuestIdentityService(GuestRepository guests, AccountGuestProperties properties, Clock clock,
        @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
        this.guests = guests; this.properties = properties; this.clock = clock; this.secureCookie = secureCookie;
    }

    /** Only a valid, active, unbound database mapping establishes guest identity. */
    public Optional<AccountGuest> getCurrentGuest(HttpServletRequest request) {
        Object cached = request.getAttribute(REQUEST_GUEST);
        if (cached instanceof GuestLookup lookup) return lookup.guest();
        Optional<String> token = readToken(request);
        Optional<AccountGuest> guest = Optional.empty();
        if (token.isPresent()) {
            try {
                guest = guests.findByTokenHash(hash(token.get())).filter(value -> value.isActiveAt(clock.instant()));
            } catch (DataAccessException unavailable) { throw storageUnavailable(); }
        }
        request.setAttribute(REQUEST_GUEST, new GuestLookup(guest));
        return guest;
    }

    /** Called only by the CSRF-protected creation endpoint. Valid existing identities keep their expiry. */
    public AccountGuest ensureGuest(HttpServletRequest request, HttpServletResponse response) {
        Optional<AccountGuest> existing = getCurrentGuest(request);
        if (existing.isPresent()) return existing.get();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated() && authentication.getPrincipal() instanceof AccountPrincipal) {
            throw new AccountException(HttpStatus.CONFLICT, "ACCOUNT_ALREADY_AUTHENTICATED", "已登录账号无需创建游客空间");
        }
        guests.requireAvailable();
        limitCreation(request, response);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AccountGuest guest = new AccountGuest(UUID.randomUUID().toString(), hash(token), "ACTIVE",
            now.plus(properties.getLifetime()), null, 1, now);
        try { guests.insert(guest); }
        catch (DataAccessException unavailable) { throw storageUnavailable(); }
        // Emit the bearer cookie only after successful persistence.
        setGuestCookie(response, token, Duration.between(now, guest.expiresAt()));
        request.setAttribute(REQUEST_GUEST, new GuestLookup(Optional.of(guest)));
        return guest;
    }

    public void clearGuestCookie(HttpServletResponse response) { setGuestCookie(response, "", Duration.ZERO); }

    /** Revoke server access before clearing the cookie, so copied bearer cookies cannot survive logout. */
    public void revokeCurrentGuest(HttpServletRequest request, HttpServletResponse response) {
        Optional<AccountGuest> current = getCurrentGuest(request);
        try {
            for (int attempt = 0; current.isPresent() && attempt < 3; attempt++) {
                AccountGuest guest = current.get();
                if (guests.revokeActive(guest.guestId(), guest.rowVersion())) {
                    current = Optional.empty();
                } else {
                    current = guests.findById(guest.guestId()).filter(value -> value.isActiveAt(clock.instant()));
                }
            }
            if (current.isPresent()) throw storageUnavailable();
        } catch (DataAccessException unavailable) { throw storageUnavailable(); }
        request.setAttribute(REQUEST_GUEST, new GuestLookup(Optional.empty()));
        clearGuestCookie(response);
    }

    private void setGuestCookie(HttpServletResponse response, String token, Duration remaining) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_NAME, token)
            .httpOnly(true).secure(secureCookie).sameSite("Lax").path("/").maxAge(remaining).build().toString());
    }

    private Optional<String> readToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        String token = null;
        boolean found = false;
        for (Cookie cookie : cookies) {
            if (!COOKIE_NAME.equals(cookie.getName())) continue;
            // Ambiguous duplicate bearer cookies are never accepted as a trusted identity.
            if (found) return Optional.empty();
            found = true;
            token = cookie.getValue();
        }
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(token);
            return decoded.length == 32 && Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(token)
                ? Optional.of(token) : Optional.empty();
        } catch (IllegalArgumentException invalid) { return Optional.empty(); }
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }

    private synchronized void limitCreation(HttpServletRequest request, HttpServletResponse response) {
        long hour = clock.millis() / 3600000;
        creationWindows.entrySet().removeIf(entry -> entry.getValue().hour != hour);
        String source = request.getRemoteAddr();
        CreationWindow window = creationWindows.get(source);
        if (window == null && creationWindows.size() < MAX_RATE_SOURCES) {
            window = new CreationWindow(hour); creationWindows.put(source, window);
        }
        if (window == null || ++window.creations > properties.getMaxCreationsPerHour()) {
            long retryAfter = 3600 - clock.millis() / 1000 % 3600;
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            throw new GuestRateLimitException(retryAfter);
        }
    }

    private static AccountException storageUnavailable() {
        return new AccountException(HttpStatus.SERVICE_UNAVAILABLE, "ACCOUNT_STORAGE_UNAVAILABLE", "游客身份服务暂时不可用，请稍后重试");
    }
    private record GuestLookup(Optional<AccountGuest> guest) { }
    private static final class CreationWindow {
        final long hour;
        int creations;
        CreationWindow(long hour) { this.hour = hour; }
    }
}
