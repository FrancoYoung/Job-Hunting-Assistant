package com.jobassistant.modules.account;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Test-only resources verify the permission foundation; no B/C/D/E business is implemented here. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:account_access;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.auth.max-attempts-per-minute=1000", "account.auth.max-attempts-per-identity=1000"
})
@ActiveProfiles("account-test")
@AutoConfigureMockMvc
@Import(AccountAccessHttpTest.AccessProbes.class)
class AccountAccessHttpTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    private static final String PASSWORD = "fictional access password 2026";

    @BeforeEach void reset() {
        jdbc.update("DELETE FROM account_audit_event");
        jdbc.update("DELETE FROM account_guest");
        jdbc.update("DELETE FROM account_user");
    }

    @Test void anonymousCannotEnterGuestWorkspacesOrAccountOperations() throws Exception {
        mvc.perform(get("/api/jobs/market-home")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.jobs").isArray());
        mvc.perform(get("/api/jobs/recruitments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/profile/access-probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/access-probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/resume/access-probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/ai-tools/access-probe")).andExpect(status().isUnauthorized());
    }

    @Test void trustedGuestCanReachOnlyGuestWorkspacesAndCannotImpersonateUser() throws Exception {
        Cookie guest = guest();
        mvc.perform(get("/api/profile/access-probe").cookie(guest)).andExpect(status().isOk());
        mvc.perform(get("/api/jobs/access-probe").cookie(guest)).andExpect(status().isOk());
        mvc.perform(get("/api/resume/access-probe").cookie(guest)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/ai-tools/access-probe").cookie(guest)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/users").cookie(guest)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/profile/current-user-probe").cookie(guest)).andExpect(status().isUnauthorized());
    }

    @Test void guestCannotBypassWriteLoginGateWithAValidCsrfToken() throws Exception {
        Cookie guest = guest();
        Csrf csrf = csrf(null, guest);
        mvc.perform(post("/api/resume/access-probe").cookie(guest).session(csrf.session())
                .header(csrf.header(), csrf.token()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test void usersCanReachAccountOperationsButStudentsCannotReachAdministration() throws Exception {
        User student = user("access_student", false);
        mvc.perform(get("/api/resume/access-probe").session(student.session())).andExpect(status().isOk());
        mvc.perform(get("/api/ai-tools/access-probe").session(student.session())).andExpect(status().isOk());
        mvc.perform(get("/api/admin/users").session(student.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/jobs/admin/access-probe").session(student.session())).andExpect(status().isForbidden());
    }

    @Test void resourceOwnershipSeparatesUsersEvenForAdministrator() throws Exception {
        User owner = user("resource_owner", false);
        User other = user("other_student", false);
        User admin = user("access_admin", true);
        String path = "/api/profile/owned-probe/USER/" + owner.id();
        mvc.perform(get(path).session(owner.session())).andExpect(status().isOk());
        mvc.perform(get(path).session(other.session())).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(get(path).session(admin.session())).andExpect(status().isNotFound());
    }

    @Test void guestOwnershipUsesServerSubjectAndCannotCrossGuestOrUserBoundary() throws Exception {
        Cookie first = guest();
        Cookie second = guest();
        String firstId = actorGuestId(first);
        mvc.perform(get("/api/profile/owned-probe/GUEST/" + firstId).cookie(first)).andExpect(status().isOk());
        mvc.perform(get("/api/profile/owned-probe/GUEST/" + firstId).cookie(second)).andExpect(status().isNotFound());
        mvc.perform(get("/api/profile/owned-probe/USER/" + firstId).cookie(first)).andExpect(status().isNotFound());
    }

    @Test void unknownPathsAndUnfrozenPhotoApiRemainDenied() throws Exception {
        User student = user("denied_student", false);
        mvc.perform(get("/api/unreviewed/private").session(student.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/ai-tools/photo/private").session(student.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/profile/missing-handler").session(student.session())).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private Csrf csrf(MockHttpSession session, Cookie guest) throws Exception {
        var request = get("/api/account/csrf");
        if (session != null) request.session(session);
        if (guest != null) request.cookie(guest);
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var data = json.readTree(result.getResponse().getContentAsString()).get("data");
        return new Csrf((MockHttpSession) result.getRequest().getSession(), data.get("headerName").asString(), data.get("token").asString());
    }
    private Cookie guest() throws Exception {
        Csrf csrf = csrf(null, null);
        var result = mvc.perform(post("/api/account/guest-session").session(csrf.session())
                .header(csrf.header(), csrf.token()).contentType("application/json").content("{}"))
            .andExpect(status().isOk()).andReturn();
        String header = result.getResponse().getHeaders("Set-Cookie").stream()
            .filter(value -> value.startsWith("JHA_GUEST=")).findFirst().orElseThrow();
        return org.springframework.mock.web.MockCookie.parse(header);
    }
    private String actorGuestId(Cookie cookie) throws Exception {
        var result = mvc.perform(get("/api/profile/actor-probe").cookie(cookie)).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data").get("guest").get("guestId").asString();
    }
    private User user(String username, boolean admin) throws Exception {
        Csrf csrf = csrf(null, null);
        var registration = mvc.perform(post("/api/account/register").session(csrf.session()).header(csrf.header(), csrf.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
            .andExpect(status().isCreated()).andReturn();
        String id = json.readTree(registration.getResponse().getContentAsString()).get("data").get("user").get("userId").asString();
        MockHttpSession session = (MockHttpSession) registration.getRequest().getSession();
        if (admin) {
            jdbc.update("UPDATE account_user SET role='ADMIN', auth_version=auth_version+1 WHERE id=?", id);
            Csrf loginCsrf = csrf(null, null);
            var login = mvc.perform(post("/api/account/login").session(loginCsrf.session()).header(loginCsrf.header(), loginCsrf.token())
                    .contentType("application/json").content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
            session = (MockHttpSession) login.getRequest().getSession();
        }
        return new User(id, session);
    }
    private record Csrf(MockHttpSession session, String header, String token) { }
    private record User(String id, MockHttpSession session) { }

    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    static class AccessProbes {
        private final AccountApi accounts;
        AccessProbes(AccountApi accounts) { this.accounts = accounts; }
        @GetMapping({"/api/profile/access-probe", "/api/jobs/access-probe", "/api/resume/access-probe", "/api/ai-tools/access-probe"})
        ApiResponse<String> accessible() { return ApiResponse.ok("TEST_ONLY"); }
        @PostMapping("/api/resume/access-probe") ApiResponse<String> write() { return ApiResponse.ok("TEST_ONLY"); }
        @GetMapping("/api/profile/owned-probe/{ownerKind}/{ownerId}")
        ApiResponse<String> owned(@PathVariable String ownerKind, @PathVariable String ownerId) {
            accounts.requireOwner(ownerKind, ownerId); return ApiResponse.ok("TEST_ONLY");
        }
        @GetMapping("/api/profile/current-user-probe") ApiResponse<?> user() { return ApiResponse.ok(accounts.currentUser()); }
        @GetMapping("/api/profile/actor-probe") ApiResponse<?> actor() { return ApiResponse.ok(accounts.currentActor()); }
    }
}
