package com.jobassistant.modules.account;

import com.jobassistant.modules.account.security.AccountSessionService;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the real account repository and security filter chain, without test authentication bypasses. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:account_http;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.auth.max-attempts-per-minute=1000",
    "account.auth.max-attempts-per-identity=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("account-test")
class AccountAuthHttpTest {
    private static final String PASSWORD = "correct horse battery staple";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;

    @BeforeEach
    void clearAccounts() {
        jdbc.update("DELETE FROM account_user");
    }

    @Test
    void anonymousIdentityAndCsrfHaveExplicitNonCacheableResponses() throws Exception {
        mvc.perform(get("/api/account/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data.kind").value("ANONYMOUS"))
            .andExpect(jsonPath("$.data.user").isEmpty())
            .andExpect(jsonPath("$.data.guestAvailable").value(false))
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));

        Csrf csrf = csrf(null);
        assertThat(csrf.token()).isNotBlank();
        assertThat(csrf.headerName()).isNotBlank();
        assertThat(csrf.session()).isNotNull();
        mvc.perform(get("/api/resume/private").session(csrf.session()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void avatarUploadIsSanitizedPersistentOwnerScopedAndCsrfProtected() throws Exception {
        var alice = register("avatar_alice", PASSWORD);
        mvc.perform(get("/api/account/avatar").session(alice)).andExpect(status().isOk()).andExpect(jsonPath("$.data.image").isEmpty());
        var token = csrf(alice);
        mvc.perform(put("/api/account/avatar").session(alice).contentType("image/png").content(avatarPng(40, 20)))
            .andExpect(status().isForbidden());
        var saved = mvc.perform(put("/api/account/avatar").session(alice).header(token.headerName(), token.token()).contentType("image/png").content(avatarPng(40, 20)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store"))).andReturn();
        String image = json.readTree(saved.getResponse().getContentAsString()).path("data").path("image").asString();
        assertThat(image).startsWith("data:image/png;base64,");
        var png = java.util.Base64.getDecoder().decode(image.substring(image.indexOf(',') + 1));
        var decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        assertThat(decoded.getWidth()).isEqualTo(256); assertThat(decoded.getHeight()).isEqualTo(256);
        assertIdentity(alice, "avatar_alice");
        var bob = register("avatar_bob", PASSWORD);
        mvc.perform(get("/api/account/avatar").session(bob)).andExpect(status().isOk()).andExpect(jsonPath("$.data.image").isEmpty());
        var login = mvc.perform(write("/api/account/login", csrf(null), Map.of("username", "avatar_alice", "password", PASSWORD))).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/account/avatar").session(session(login))).andExpect(status().isOk()).andExpect(jsonPath("$.data.image").value(image));
        var clearing = csrf(alice);
        mvc.perform(delete("/api/account/avatar").session(alice).header(clearing.headerName(), clearing.token())).andExpect(status().isOk()).andExpect(jsonPath("$.data.image").isEmpty());
        assertThat(jdbc.queryForObject("SELECT avatar_png FROM account_user WHERE username_normalized='avatar_alice'", byte[].class)).isNull();
    }

    @Test
    void avatarsRejectAnonymousOversizedCorruptAndExcessiveDimensions() throws Exception {
        mvc.perform(get("/api/account/avatar")).andExpect(status().isUnauthorized());
        var user = register("avatar_validation", PASSWORD); var token = csrf(user);
        for (byte[] invalid : new byte[][] { new byte[0], "<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8) })
            mvc.perform(put("/api/account/avatar").session(user).header(token.headerName(), token.token()).content(invalid)).andExpect(status().isBadRequest());
        mvc.perform(put("/api/account/avatar").session(user).header(token.headerName(), token.token()).content(new byte[2 * 1024 * 1024 + 1]))
            .andExpect(status().isPayloadTooLarge());
        mvc.perform(put("/api/account/avatar").session(user).header(token.headerName(), token.token()).content(avatarPng(5000, 1)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AVATAR_DIMENSIONS"));
        mvc.perform(get("/api/account/avatar").session(user)).andExpect(status().isOk()).andExpect(jsonPath("$.data.image").isEmpty());
    }

    private byte[] avatarPng(int width, int height) throws Exception {
        var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); graphics.setColor(new java.awt.Color(29, 107, 80)); graphics.fillRect(0, 0, width, height); graphics.dispose();
        var output = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(image, "PNG", output); return output.toByteArray();
    }

    @Test
    void changingPasswordVerifiesCurrentPasswordAndRevokesEveryOldSession() throws Exception {
        var first = register("password_student", PASSWORD);
        var otherLogin = mvc.perform(write("/api/account/login", csrf(null), Map.of("username", "password_student", "password", PASSWORD)))
            .andExpect(status().isOk()).andReturn();
        var other = session(otherLogin);
        var before = csrf(first);
        var newPassword = " new secure password with spaces ";
        mvc.perform(write("/api/account/password", before, Map.of("currentPassword", "wrong secure password", "newPassword", newPassword)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        assertIdentity(first, "password_student");
        mvc.perform(write("/api/account/password", before, Map.of("currentPassword", PASSWORD, "newPassword", PASSWORD)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
        mvc.perform(write("/api/account/password", before, Map.of("currentPassword", PASSWORD, "newPassword", newPassword, "userId", "another-account")))
            .andExpect(status().isBadRequest());
        var result = mvc.perform(write("/api/account/password", before, Map.of("currentPassword", PASSWORD, "newPassword", newPassword)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.changed").value(true))
            .andExpect(jsonPath("$.data.reauthenticationRequired").value(true)).andReturn();
        assertThat(first.isInvalid()).isTrue();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD, newPassword);
        mvc.perform(get("/api/account/me").session(other)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        assertThat(other.isInvalid()).isTrue();
        mvc.perform(write("/api/account/login", csrf(null), Map.of("username", "password_student", "password", PASSWORD)))
            .andExpect(status().isUnauthorized());
        mvc.perform(write("/api/account/login", csrf(null), Map.of("username", "password_student", "password", newPassword)))
            .andExpect(status().isOk());
        var hash = jdbc.queryForObject("SELECT password_hash FROM account_user WHERE username_normalized='password_student'", String.class);
        assertThat(passwords.matches(newPassword, hash)).isTrue();
        assertThat(jdbc.queryForObject("SELECT auth_version FROM account_user WHERE username_normalized='password_student'", Long.class)).isEqualTo(2L);
    }

    @Test
    void passwordChangeRequiresAuthenticationCsrfAndValidNewPassword() throws Exception {
        mvc.perform(write("/api/account/password", csrf(null), Map.of("currentPassword", PASSWORD, "newPassword", "new secure password")))
            .andExpect(status().isUnauthorized());
        var loggedIn = register("password_boundary", PASSWORD);
        mvc.perform(post("/api/account/password").session(loggedIn).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "newPassword", "new secure password"))))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(write("/api/account/password", csrf(loggedIn), Map.of("currentPassword", PASSWORD, "newPassword", "short")))
            .andExpect(status().isBadRequest());
        assertIdentity(loggedIn, "password_boundary");
    }

    @Test
    void registrationPersistsOnlyAStudentAndAnArgon2HashThenEstablishesTheSession() throws Exception {
        Csrf csrf = csrf(null);
        String previousSessionId = csrf.session().getId();
        MvcResult result = mvc.perform(write("/api/account/register", csrf,
                Map.of("username", "  Student_ONE  ", "password", PASSWORD)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data.authenticated").value(true))
            .andExpect(jsonPath("$.data.user.username").value("student_one"))
            .andExpect(jsonPath("$.data.user.role").value("STUDENT"))
            .andExpect(jsonPath("$.data.user.userId").isNotEmpty())
            .andExpect(jsonPath("$.data.user.password").doesNotExist())
            .andExpect(jsonPath("$.data.user.passwordHash").doesNotExist())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn();

        Map<String, Object> stored = jdbc.queryForMap(
            "SELECT username_normalized, password_hash, role, status FROM account_user");
        String hash = (String) stored.get("password_hash");
        assertThat(stored.get("username_normalized")).isEqualTo("student_one");
        assertThat(stored.get("role")).isEqualTo("STUDENT");
        assertThat(stored.get("status")).isEqualTo("ACTIVE");
        assertThat(hash).startsWith("{argon2}").doesNotContain(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(hash, PASSWORD);

        MockHttpSession session = session(result);
        assertThat(session.getId()).isNotEqualTo(previousSessionId);
        assertThat(session.getMaxInactiveInterval()).isEqualTo(30 * 60);
        assertIdentity(session, "student_one");
        assertIdentity(session, "student_one");
    }

    @Test
    void normalizedUsernameUniquenessIsEnforcedWithoutReplacingTheOriginalAccount() throws Exception {
        register("Case_User", PASSWORD);
        Csrf otherBrowser = csrf(null);
        mvc.perform(write("/api/account/register", otherBrowser,
                Map.of("username", "  CASE_USER  ", "password", "different secure password")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isEqualTo(1);
        String hash = jdbc.queryForObject("SELECT password_hash FROM account_user", String.class);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(passwords.matches("different secure password", hash)).isFalse();
    }

    @Test
    void registrationRejectsClientSuppliedRolesAndIdentities() throws Exception {
        for (String field : new String[] { "role", "userId", "status" }) {
            Csrf csrf = csrf(null);
            mvc.perform(write("/api/account/register", csrf,
                    Map.of("username", "role_injection", "password", PASSWORD, field, "ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();
    }

    @Test
    void invalidUsernamesAndPasswordLengthsDoNotCreateAccounts() throws Exception {
        for (String username : new String[] { "abc", "a".repeat(33), "student-name", "大学生用户" }) {
            mvc.perform(write("/api/account/register", csrf(null),
                    Map.of("username", username, "password", PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String password : new String[] { "a".repeat(11), "a".repeat(129), "😀".repeat(11) }) {
            MvcResult result = mvc.perform(write("/api/account/register", csrf(null),
                    Map.of("username", "invalid_password", "password", password)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(password);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();
    }

    @Test
    void passwordLengthUsesUnicodeCodePointsAndPreservesAllCharacters() throws Exception {
        String unicodePassword = "😀".repeat(128);
        MockHttpSession unicodeSession = register("unicode_password", unicodePassword);
        logout(unicodeSession);
        mvc.perform(write("/api/account/login", csrf(null),
                Map.of("username", "unicode_password", "password", unicodePassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.authenticated").value(true));

        String spacesPassword = "  exact password with spaces  ";
        MockHttpSession spacesSession = register("spaces_password", spacesPassword);
        logout(spacesSession);
        Csrf loginCsrf = csrf(null);
        mvc.perform(write("/api/account/login", loginCsrf,
                Map.of("username", "spaces_password", "password", spacesPassword.trim())))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(write("/api/account/login", loginCsrf,
                Map.of("username", "spaces_password", "password", spacesPassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.authenticated").value(true));
    }

    @Test
    void wrongPasswordAndUnknownUsernameShareTheSamePublicError() throws Exception {
        MockHttpSession registered = register("known_student", PASSWORD);
        logout(registered);
        Csrf csrf = csrf(null);
        MvcResult wrongPassword = mvc.perform(write("/api/account/login", csrf,
                Map.of("username", "known_student", "password", "incorrect password")))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
            .andReturn();
        MvcResult unknownUsername = mvc.perform(write("/api/account/login", csrf,
                Map.of("username", "unknown_student", "password", "incorrect password")))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
            .andReturn();
        assertThat(json.readTree(wrongPassword.getResponse().getContentAsString()))
            .isEqualTo(json.readTree(unknownUsername.getResponse().getContentAsString()));
        assertAnonymous(csrf.session());
    }

    @Test
    void missingOrNullCredentialsUseTheSameErrorAsAnUnknownAccount() throws Exception {
        logout(register("input_student", PASSWORD));
        Csrf csrf = csrf(null);
        MvcResult unknown = mvc.perform(write("/api/account/login", csrf,
                Map.of("username", "unknown_student", "password", "incorrect password")))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
            .andReturn();
        var expected = json.readTree(unknown.getResponse().getContentAsString());
        String[] missingOrNullInputs = {
            "{}",
            "{\"username\":\"input_student\"}",
            "{\"username\":\"input_student\",\"password\":null}",
            "{\"password\":\"correct horse battery staple\"}",
            "{\"username\":null,\"password\":\"correct horse battery staple\"}",
            "{\"username\":null,\"password\":null}"
        };
        for (String body : missingOrNullInputs) {
            MvcResult result = mvc.perform(post("/api/account/login").session(csrf.session())
                    .header(csrf.headerName(), csrf.token()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();
            assertThat(json.readTree(result.getResponse().getContentAsString())).isEqualTo(expected);
        }
        assertAnonymous(csrf.session());
    }

    @Test
    void oversizedCredentialRequestsAreRejectedBeforePersistenceOrAuthentication() throws Exception {
        for (String path : new String[] { "/api/account/register", "/api/account/login" }) {
            String oversizedPassword = "a".repeat(4200);
            MvcResult result = mvc.perform(write(path, csrf(null),
                    Map.of("username", "oversized_student", "password", oversizedPassword)))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value("REQUEST_TOO_LARGE"))
                .andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(oversizedPassword);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();
    }

    @Test
    void simultaneousRegistrationCreatesOneAccountAndAuthenticatesOnlyTheWinner() throws Exception {
        Csrf firstBrowser = csrf(null);
        Csrf secondBrowser = csrf(null);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<MvcResult> results;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(firstBrowser, secondBrowser).stream().map(csrf -> executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Registration start timed out");
                return mvc.perform(write("/api/account/register", csrf,
                    Map.of("username", "concurrent_student", "password", PASSWORD))).andReturn();
            })).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            results = List.of(attempts.get(0).get(10, TimeUnit.SECONDS), attempts.get(1).get(10, TimeUnit.SECONDS));
        }
        assertThat(results.stream().map(result -> result.getResponse().getStatus()).toList())
            .containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user WHERE username_normalized = ?",
            Integer.class, "concurrent_student")).isEqualTo(1);
        for (MvcResult result : results) {
            if (result.getResponse().getStatus() == 201) {
                assertIdentity(session(result), "concurrent_student");
            } else {
                assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("USERNAME_TAKEN");
                assertAnonymous(session(result));
            }
        }
    }

    @Test
    void loginRotatesSessionAndCsrfThenKeepsIdentityOnSubsequentRequests() throws Exception {
        logout(register("login_student", PASSWORD));
        Csrf previous = csrf(null);
        String previousId = previous.session().getId();
        MvcResult result = mvc.perform(write("/api/account/login", previous,
                Map.of("username", " LOGIN_STUDENT ", "password", PASSWORD)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.authenticated").value(true))
            .andReturn();

        MockHttpSession loggedIn = session(result);
        assertThat(loggedIn.getId()).isNotEqualTo(previousId);
        Csrf fresh = csrf(loggedIn);
        assertThat(fresh.token()).isNotEqualTo(previous.token());
        mvc.perform(write("/api/account/logout", previous, Map.of()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertIdentity(loggedIn, "login_student");
        assertIdentity(loggedIn, "login_student");
        mvc.perform(write("/api/account/logout", fresh, Map.of()))
            .andExpect(status().isOk());
        assertThat(loggedIn.isInvalid()).isTrue();
    }

    @Test
    void registrationAlsoInvalidatesTheAnonymousCsrfToken() throws Exception {
        Csrf anonymous = csrf(null);
        MvcResult registered = mvc.perform(write("/api/account/register", anonymous,
                Map.of("username", "register_rotation", "password", PASSWORD)))
            .andExpect(status().isCreated())
            .andReturn();
        MockHttpSession loggedIn = session(registered);
        csrf(loggedIn);
        mvc.perform(write("/api/account/logout", anonymous, Map.of()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertIdentity(loggedIn, "register_rotation");
    }

    @Test
    void allCredentialWritesRequireCsrfAndFailedRequestsHaveNoSideEffects() throws Exception {
        for (String path : new String[] { "/api/account/register", "/api/account/login", "/api/account/logout" }) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("username", "csrf_student", "password", PASSWORD))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user", Integer.class)).isZero();

        MockHttpSession authenticated = register("csrf_student", PASSWORD);
        mvc.perform(post("/api/account/logout").session(authenticated)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertIdentity(authenticated, "csrf_student");
    }

    @Test
    void logoutInvalidatesTheOldSessionAndRepeatedLogoutIsSafe() throws Exception {
        MockHttpSession loggedIn = register("logout_student", PASSWORD);
        String previousId = loggedIn.getId();
        logout(loggedIn);
        assertThat(loggedIn.isInvalid()).isTrue();
        mvc.perform(get("/api/account/me").cookie(new Cookie("JSESSIONID", previousId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.kind").value("ANONYMOUS"));
        mvc.perform(get("/api/resume/private").cookie(new Cookie("JSESSIONID", previousId)))
            .andExpect(status().isUnauthorized());
        mvc.perform(write("/api/account/logout", csrf(null), Map.of()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.loggedOut").value(true));
    }

    @Test
    void studentSessionDoesNotOpenUnimplementedBusinessOrAdminRoutes() throws Exception {
        MockHttpSession loggedIn = register("limited_student", PASSWORD);
        mvc.perform(get("/api/admin/users").session(loggedIn))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/unreviewed/private").session(loggedIn))
            .andExpect(status().isForbidden());
    }

    @Test
    void disablingAnAccountRevokesExistingSessionsImmediatelyAndDoesNotRevealItsStatusToWrongPasswords() throws Exception {
        MockHttpSession loggedIn = register("disabled_student", PASSWORD);
        jdbc.update("UPDATE account_user SET status = 'DISABLED', auth_version = auth_version + 1 WHERE username_normalized = ?",
            "disabled_student");
        mvc.perform(get("/api/account/me").session(loggedIn))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        assertThat(loggedIn.isInvalid()).isTrue();

        Csrf csrf = csrf(null);
        mvc.perform(write("/api/account/login", csrf,
                Map.of("username", "disabled_student", "password", "incorrect password")))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(write("/api/account/login", csrf,
                Map.of("username", "disabled_student", "password", PASSWORD)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void authenticationVersionChangeRequiresNewLogin() throws Exception {
        MockHttpSession loggedIn = register("version_student", PASSWORD);
        jdbc.update("UPDATE account_user SET auth_version = auth_version + 1 WHERE username_normalized = ?", "version_student");
        mvc.perform(get("/api/account/me").session(loggedIn))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        assertThat(loggedIn.isInvalid()).isTrue();
        MvcResult login = mvc.perform(write("/api/account/login", csrf(null),
                Map.of("username", "version_student", "password", PASSWORD)))
            .andExpect(status().isOk())
            .andReturn();
        assertIdentity(session(login), "version_student");
    }

    @Test
    void absoluteSessionDeadlineIsEnforcedEvenWhenTheSessionWasRecentlyActive() throws Exception {
        MockHttpSession loggedIn = register("absolute_expiry", PASSWORD);
        loggedIn.setAttribute(AccountSessionService.STARTED_AT,
            System.currentTimeMillis() - Duration.ofHours(13).toMillis());
        loggedIn.setAttribute(AccountSessionService.LAST_ACTIVITY_AT, System.currentTimeMillis());
        mvc.perform(get("/api/account/me").session(loggedIn))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        assertThat(loggedIn.isInvalid()).isTrue();
    }

    @Test
    void idleSessionDeadlineIsEnforcedWithoutWaitingThirtyMinutes() throws Exception {
        MockHttpSession loggedIn = register("idle_expiry", PASSWORD);
        loggedIn.setAttribute(AccountSessionService.LAST_ACTIVITY_AT,
            System.currentTimeMillis() - Duration.ofMinutes(31).toMillis());
        mvc.perform(get("/api/account/me").session(loggedIn))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        assertThat(loggedIn.isInvalid()).isTrue();
    }

    private Csrf csrf(MockHttpSession session) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/account/csrf");
        if (session != null) request.session(session);
        MvcResult result = mvc.perform(request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("OK"))
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn();
        var data = json.readTree(result.getResponse().getContentAsString()).get("data");
        return new Csrf(session(result), data.get("headerName").asString(), data.get("token").asString());
    }

    private MockHttpServletRequestBuilder write(String path, Csrf csrf, Map<String, String> body) throws Exception {
        return post(path).session(csrf.session()).header(csrf.headerName(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private MockHttpSession register(String username, String password) throws Exception {
        return session(mvc.perform(write("/api/account/register", csrf(null),
                Map.of("username", username, "password", password)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.authenticated").value(true))
            .andReturn());
    }

    private void logout(MockHttpSession session) throws Exception {
        mvc.perform(write("/api/account/logout", csrf(session), Map.of()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.loggedOut").value(true));
    }

    private void assertIdentity(MockHttpSession session, String username) throws Exception {
        mvc.perform(get("/api/account/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.kind").value("USER"))
            .andExpect(jsonPath("$.data.user.username").value(username))
            .andExpect(jsonPath("$.data.user.role").value("STUDENT"))
            .andExpect(jsonPath("$.data.guestAvailable").value(false));
    }

    private void assertAnonymous(MockHttpSession session) throws Exception {
        mvc.perform(get("/api/account/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.kind").value("ANONYMOUS"))
            .andExpect(jsonPath("$.data.user").isEmpty());
    }

    private MockHttpSession session(MvcResult result) {
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private record Csrf(MockHttpSession session, String headerName, String token) { }
}
