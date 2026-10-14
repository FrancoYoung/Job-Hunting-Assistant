package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.security.AccountGuestProperties;
import com.jobassistant.modules.account.security.AccountSessionService;
import com.jobassistant.modules.account.service.GuestIdentityService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Guest cookies are exercised against real JDBC rows and the complete security filter chain. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:guest_http;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.auth.max-attempts-per-minute=1000", "account.auth.max-attempts-per-identity=1000",
    "account.guest.max-creations-per-hour=1000", "server.servlet.session.cookie.secure=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("account-test")
class GuestHttpTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired GuestRepository guests;
    @Autowired AccountGuestProperties properties;
    @Autowired Clock clock;
    @Autowired ObjectMapper json;

    @BeforeEach void clearData() {
        jdbc.update("DELETE FROM account_guest");
        jdbc.update("DELETE FROM account_user");
    }

    @Test void createsOpaqueCookieAndPersistsHashWithoutExposingTheGuestIdOrToken() throws Exception {
        CreatedGuest created = createGuest();
        String cookieHeader = guestCookieHeader(created.result());
        assertThat(cookieHeader).contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/", "Max-Age=604800")
            .doesNotContain("Domain=");
        assertThat(Base64.getUrlDecoder().decode(created.cookie().getValue())).hasSize(32);
        AccountGuest stored = persistedGuest(created.cookie());
        assertThat(stored.tokenHash()).isEqualTo(hash(created.cookie().getValue())).isNotEqualTo(created.cookie().getValue());
        assertThat(stored.status()).isEqualTo("ACTIVE");
        assertThat(stored.boundUserId()).isNull();
        assertThat(created.result().getResponse().getContentAsString())
            .doesNotContain(stored.guestId(), stored.tokenHash(), created.cookie().getValue());
        assertThat(created.csrf().session().getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
    }

    @Test void repeatedCreationReusesOneStoredIdentityWithoutSlidingExpiry() throws Exception {
        CreatedGuest created = createGuest();
        AccountGuest original = persistedGuest(created.cookie());
        MvcResult repeated = mvc.perform(write("/api/account/guest-session", created.csrf(), Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.guestAvailable").value(true)).andReturn();
        assertThat(guestCookieHeaderOrNull(repeated)).isNull();
        assertThat(persistedGuest(created.cookie())).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest", Integer.class)).isEqualTo(1);
    }

    @Test void refreshWithoutLoginSessionRestoresGuestFromThePersistentCookie() throws Exception {
        CreatedGuest created = createGuest();
        MvcResult refreshed = mvc.perform(get("/api/account/me").cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("GUEST"))
            .andExpect(jsonPath("$.data.user").isEmpty()).andExpect(jsonPath("$.data.guestAvailable").value(true))
            .andExpect(jsonPath("$.data.guestId").doesNotExist()).andReturn();
        assertThat(refreshed.getRequest().getSession(false)).isNull();
        mvc.perform(get("/api/account/me").cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("GUEST"));
    }

    @Test void aFreshServiceInstanceResolvesTheSamePersistedGuestRatherThanAnInMemoryRegistry() throws Exception {
        CreatedGuest created = createGuest();
        AccountGuest original = persistedGuest(created.cookie());
        GuestIdentityService fresh = new GuestIdentityService(guests, properties, clock, true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(created.cookie());
        assertThat(fresh.getCurrentGuest(request)).contains(original);
    }

    @Test void expiredCookieCannotAccessOldSpaceAndExplicitCreationGetsADifferentToken() throws Exception {
        CreatedGuest created = createGuest();
        AccountGuest original = persistedGuest(created.cookie());
        jdbc.update("UPDATE account_guest SET expires_at = ? WHERE id = ?",
            Timestamp.from(Instant.now().minusSeconds(60)), original.guestId());
        assertAnonymous(created.cookie());
        MvcResult replacement = mvc.perform(write("/api/account/guest-session", created.csrf(), Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andReturn();
        Cookie newCookie = cookie(replacement);
        assertThat(newCookie.getValue()).isNotEqualTo(created.cookie().getValue());
        assertThat(persistedGuest(newCookie).guestId()).isNotEqualTo(original.guestId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest", Integer.class)).isEqualTo(2);
        assertAnonymous(created.cookie());
    }

    @Test void boundAndRevokedTokensNeverGrantGuestIdentity() throws Exception {
        CreatedGuest created = createGuest();
        String guestId = persistedGuest(created.cookie()).guestId();
        jdbc.update("UPDATE account_guest SET status = 'BOUND', bound_user_id = 'user_demo_1', row_version = row_version + 1 WHERE id = ?", guestId);
        assertAnonymous(created.cookie());
        jdbc.update("UPDATE account_guest SET status = 'REVOKED', bound_user_id = NULL, row_version = row_version + 1 WHERE id = ?", guestId);
        assertAnonymous(created.cookie());
    }

    @Test void clientGuestIdFieldsAreRejectedInsteadOfChoosingAnOwner() throws Exception {
        Csrf csrf = csrf(null);
        mvc.perform(write("/api/account/guest-session", csrf, Map.of("guestId", "another_guest_space")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest", Integer.class)).isZero();
        Cookie fake = new Cookie(GuestIdentityService.COOKIE_NAME,
            Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));
        mvc.perform(get("/api/account/me").cookie(fake).param("guestId", "another_guest_space"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("ANONYMOUS"));
    }

    @Test void guestCreationRequiresCsrfAndFailureDoesNotPersistAnIdentity() throws Exception {
        mvc.perform(post("/api/account/guest-session").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest", Integer.class)).isZero();
    }

    @Test void guestCookieDoesNotGrantAdminOrResumeAndAiAccess() throws Exception {
        CreatedGuest created = createGuest();
        for (String path : new String[] { "/api/admin/users", "/api/resume/private", "/api/ai-tools/private" }) {
            mvc.perform(get(path).cookie(created.cookie()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        mvc.perform(write("/api/resume/save", created.csrf(), Map.of()).cookie(created.cookie()))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test void loginKeepsTheExistingGuestCookieUnboundForLaterContinuation() throws Exception {
        CreatedGuest created = createGuest();
        AccountGuest original = persistedGuest(created.cookie());
        MvcResult registration = mvc.perform(write("/api/account/register", created.csrf(),
                Map.of("username", "guest_to_user", "password", "correct horse battery staple")).cookie(created.cookie()))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.data.authenticated").value(true)).andReturn();
        MockHttpSession loggedIn = (MockHttpSession) registration.getRequest().getSession(false);
        assertThat(guestCookieHeaderOrNull(registration)).isNull();
        mvc.perform(get("/api/account/me").session(loggedIn).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("USER"))
            .andExpect(jsonPath("$.data.user.username").value("guest_to_user"))
            .andExpect(jsonPath("$.data.guestAvailable").value(true));
        Csrf authenticatedCsrf = csrf(loggedIn);
        mvc.perform(write("/api/account/guest-session", authenticatedCsrf, Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.guestAvailable").value(true));
        assertThat(persistedGuest(created.cookie())).isEqualTo(original);
    }

    @Test void loggedInUserWithoutGuestCookieCannotCreateAnExtraAnonymousSpace() throws Exception {
        MvcResult registration = mvc.perform(write("/api/account/register", csrf(null),
                Map.of("username", "user_without_guest", "password", "correct horse battery staple")))
            .andExpect(status().isCreated()).andReturn();
        MockHttpSession userSession = (MockHttpSession) registration.getRequest().getSession(false);
        mvc.perform(write("/api/account/guest-session", csrf(userSession), Map.of()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_ALREADY_AUTHENTICATED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_guest", Integer.class)).isZero();
    }

    @Test void logoutRevokesCopiedGuestTokensOnTheServerAndClearsTheBrowserCookie() throws Exception {
        CreatedGuest created = createGuest();
        String guestId = persistedGuest(created.cookie()).guestId();
        MvcResult logout = mvc.perform(write("/api/account/logout", created.csrf(), Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedOut").value(true)).andReturn();
        assertThat(guestCookieHeader(logout)).contains("JHA_GUEST=;", "Max-Age=0", "HttpOnly", "Secure", "SameSite=Lax");
        assertThat(guests.findById(guestId).orElseThrow().status()).isEqualTo("REVOKED");
        assertThat(created.csrf().session().isInvalid()).isTrue();
        assertAnonymous(created.cookie());
        mvc.perform(get("/api/resume/private").cookie(created.cookie()))
            .andExpect(status().isUnauthorized());
    }

    @Test void logoutOfALoggedInUserAlsoRevokesItsUnboundGuestCredential() throws Exception {
        CreatedGuest created = createGuest();
        String guestId = persistedGuest(created.cookie()).guestId();
        MvcResult registered = mvc.perform(write("/api/account/register", created.csrf(),
                Map.of("username", "logout_with_guest", "password", "correct horse battery staple")).cookie(created.cookie()))
            .andExpect(status().isCreated()).andReturn();
        MockHttpSession userSession = (MockHttpSession) registered.getRequest().getSession(false);
        MvcResult logout = mvc.perform(write("/api/account/logout", csrf(userSession), Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedOut").value(true)).andReturn();
        assertThat(userSession.isInvalid()).isTrue();
        assertThat(guestCookieHeader(logout)).contains("Max-Age=0");
        assertThat(guests.findById(guestId).orElseThrow().status()).isEqualTo("REVOKED");
        assertAnonymous(created.cookie());
    }

    @ParameterizedTest
    @ValueSource(strings = { "absolute-expiry", "disabled", "version-changed" })
    void logoutStillRevokesGuestCredentialWhenTheUserSessionHasBecomeInvalid(String invalidation) throws Exception {
        CreatedGuest created = createGuest();
        String guestId = persistedGuest(created.cookie()).guestId();
        MvcResult registered = mvc.perform(write("/api/account/register", created.csrf(),
                Map.of("username", "invalid_user_logout", "password", "correct horse battery staple")).cookie(created.cookie()))
            .andExpect(status().isCreated()).andReturn();
        MockHttpSession userSession = (MockHttpSession) registered.getRequest().getSession(false);
        Csrf beforeInvalidation = csrf(userSession);
        switch (invalidation) {
            case "absolute-expiry" -> userSession.setAttribute(AccountSessionService.STARTED_AT,
                System.currentTimeMillis() - Duration.ofHours(13).toMillis());
            case "disabled" -> jdbc.update("""
                UPDATE account_user SET status = 'DISABLED', auth_version = auth_version + 1
                WHERE username_normalized = 'invalid_user_logout'
                """);
            case "version-changed" -> jdbc.update("""
                UPDATE account_user SET auth_version = auth_version + 1
                WHERE username_normalized = 'invalid_user_logout'
                """);
            default -> throw new IllegalArgumentException("Unknown session invalidation case");
        }

        MvcResult logout = mvc.perform(write("/api/account/logout", beforeInvalidation, Map.of()).cookie(created.cookie()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedOut").value(true)).andReturn();
        assertThat(userSession.isInvalid()).isTrue();
        assertThat(guestCookieHeader(logout)).contains("Max-Age=0");
        assertThat(guests.findById(guestId).orElseThrow().status()).isEqualTo("REVOKED");
        assertAnonymous(created.cookie());
    }

    private CreatedGuest createGuest() throws Exception {
        Csrf csrf = csrf(null);
        MvcResult result = mvc.perform(write("/api/account/guest-session", csrf, Map.of()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data.guestAvailable").value(true)).andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
            .andExpect(jsonPath("$.data.guestId").doesNotExist()).andExpect(jsonPath("$.data.token").doesNotExist())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn();
        return new CreatedGuest(csrf, cookie(result), result);
    }
    private Csrf csrf(MockHttpSession session) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/account/csrf");
        if (session != null) request.session(session);
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var data = json.readTree(result.getResponse().getContentAsString()).get("data");
        return new Csrf((MockHttpSession) result.getRequest().getSession(false), data.get("headerName").asString(), data.get("token").asString());
    }
    private MockHttpServletRequestBuilder write(String path, Csrf csrf, Map<String, String> body) throws Exception {
        return post(path).session(csrf.session()).header(csrf.header(), csrf.token()).contentType("application/json")
            .content(json.writeValueAsString(body));
    }
    private void assertAnonymous(Cookie cookie) throws Exception {
        mvc.perform(get("/api/account/me").cookie(cookie)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.kind").value("ANONYMOUS")).andExpect(jsonPath("$.data.guestAvailable").value(false));
    }
    private AccountGuest persistedGuest(Cookie cookie) throws Exception { return guests.findByTokenHash(hash(cookie.getValue())).orElseThrow(); }
    private static Cookie cookie(MvcResult result) {
        String pair = guestCookieHeader(result).split(";", 2)[0];
        return new Cookie(GuestIdentityService.COOKIE_NAME, pair.substring(GuestIdentityService.COOKIE_NAME.length() + 1));
    }
    private static String guestCookieHeader(MvcResult result) { return java.util.Objects.requireNonNull(guestCookieHeaderOrNull(result)); }
    private static String guestCookieHeaderOrNull(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie").stream()
            .filter(value -> value.startsWith(GuestIdentityService.COOKIE_NAME + "=")).findFirst().orElse(null);
    }
    private static String hash(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
    }
    private record Csrf(MockHttpSession session, String header, String token) { }
    private record CreatedGuest(Csrf csrf, Cookie cookie, MvcResult result) { }
}
