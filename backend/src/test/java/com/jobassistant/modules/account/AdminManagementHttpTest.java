package com.jobassistant.modules.account;

import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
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
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP/security/repository tests. Administrator fixtures exist only in this isolated H2 database. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:admin_http;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.auth.max-attempts-per-minute=1000", "account.auth.max-attempts-per-identity=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("account-test")
class AdminManagementHttpTest {
    private static final String PASSWORD = "correct horse battery staple";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;

    @BeforeEach void clearAccounts() {
        jdbc.update("DELETE FROM account_audit_event");
        jdbc.update("DELETE FROM account_user");
    }

    @Test void anonymousAndStudentsCannotReadOrManageUsers() throws Exception {
        String target = seed("target_student", "STUDENT", "ACTIVE");
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        MockHttpSession student = login("target_student");
        mvc.perform(get("/api/admin/users").session(student)).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(change(target, csrf(student), "DISABLED", 1)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM account_user WHERE id=?", String.class, target)).isEqualTo("ACTIVE");
        assertThat(auditCount()).isZero();
    }

    @Test void realGuestIdentityCannotEnterAdministratorEndpoints() throws Exception {
        Csrf csrf = csrf(null);
        MvcResult guest = mvc.perform(post("/api/account/guest-session").session(csrf.session())
                .header(csrf.headerName(), csrf.token()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isOk()).andReturn();
        String cookie = guest.getResponse().getHeaders("Set-Cookie").stream()
            .filter(value -> value.startsWith("JHA_GUEST=")).findFirst().orElseThrow();
        Cookie bearer = new Cookie("JHA_GUEST", cookie.substring("JHA_GUEST=".length(), cookie.indexOf(';')));
        mvc.perform(get("/api/account/me").session(csrf.session()).cookie(bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("GUEST"));
        mvc.perform(get("/api/admin/users").session(csrf.session()).cookie(bearer))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test void listHasLiteralUsernameSearchStatusFilteringPaginationAndNoSecrets() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        seed("student_one", "STUDENT", "ACTIVE");
        seed("student_two", "STUDENT", "DISABLED");
        seed("studentxone", "STUDENT", "ACTIVE");
        MockHttpSession admin = login("admin_one");
        MvcResult page = mvc.perform(get("/api/admin/users").session(admin).param("query", "  STUDENT_  ")
                .param("page", "1").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
            .andExpect(jsonPath("$.data.page").value(1)).andExpect(jsonPath("$.data.size").value(1))
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].userId").isNotEmpty())
            .andExpect(jsonPath("$.data.items[0].createdAt").isNotEmpty())
            .andExpect(jsonPath("$.data.items[0].rowVersion").value(1))
            .andExpect(jsonPath("$.data.items[0].passwordHash").doesNotExist())
            .andExpect(jsonPath("$.data.items[0].authVersion").doesNotExist())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn();
        assertThat(page.getResponse().getContentAsString()).doesNotContain(PASSWORD, "{argon2}", "password_hash");
        assertThat(json.readTree(page.getResponse().getContentAsString()).get("data").get("items").get(0).propertyNames())
            .containsExactlyInAnyOrder("userId", "username", "role", "status", "createdAt", "rowVersion");
        mvc.perform(get("/api/admin/users").session(admin).param("status", "DISABLED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].username").value("student_two"));
        mvc.perform(get("/api/admin/users").session(admin).param("page", "100"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0))
            .andExpect(jsonPath("$.data.total").value(4));
    }

    @Test void invalidFiltersAndPaginationAreSafeValidationErrors() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        MockHttpSession admin = login("admin_one");
        for (var input : new String[][] {{"page", "0"}, {"page", "x"}, {"size", "101"},
            {"size", "0"}, {"status", "ENABLED"}, {"query", "' OR 1=1 --"}}) {
            mvc.perform(get("/api/admin/users").session(admin).param(input[0], input[1]))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test void disableAndEnableRevokeOldSessionsAndProduceAtomicAudit() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        String target = seed("target_student", "STUDENT", "ACTIVE");
        MockHttpSession student = login("target_student");
        String oldId = student.getId();
        Csrf admin = csrf(login("admin_one"));
        mvc.perform(change(target, admin, "DISABLED", 1)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DISABLED"))
            .andExpect(jsonPath("$.data.rowVersion").value(2));
        assertThat(jdbc.queryForObject("SELECT auth_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(2);
        mvc.perform(get("/api/account/me").session(student)).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        assertThat(student.isInvalid()).isTrue();
        assertThat(auditCount()).isEqualTo(1);
        mvc.perform(change(target, admin, "ACTIVE", 2)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("ACTIVE"))
            .andExpect(jsonPath("$.data.rowVersion").value(3));
        assertThat(jdbc.queryForObject("SELECT auth_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(3);
        assertThat(auditCount()).isEqualTo(2);
        mvc.perform(get("/api/account/me").cookie(new Cookie("JSESSIONID", oldId)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("ANONYMOUS"));
        mvc.perform(get("/api/account/me").session(login("target_student")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("USER"));
        assertThat(jdbc.queryForList("SELECT action FROM account_audit_event", String.class))
            .containsExactlyInAnyOrder("DISABLE_USER", "ENABLE_USER");
    }

    @Test void currentVersionSameStateIsIdempotentButStaleVersionAlwaysConflicts() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        String target = seed("target_student", "STUDENT", "ACTIVE");
        Csrf admin = csrf(login("admin_one"));
        mvc.perform(change(target, admin, "ACTIVE", 1)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.rowVersion").value(1));
        assertThat(auditCount()).isZero();
        mvc.perform(change(target, admin, "DISABLED", 1)).andExpect(status().isOk());
        mvc.perform(change(target, admin, "DISABLED", 2)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.rowVersion").value(2));
        mvc.perform(change(target, admin, "DISABLED", 1)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        assertThat(auditCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT auth_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(2);
    }

    @Test void selfAndOtherAdministratorCannotBeDisabledOrEnabled() throws Exception {
        String self = seed("admin_one", "ADMIN", "ACTIVE");
        String other = seed("admin_two", "ADMIN", "ACTIVE");
        Csrf admin = csrf(login("admin_one"));
        for (String target : new String[] {self, other}) {
            mvc.perform(change(target, admin, "DISABLED", 1)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        assertThat(auditCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_user WHERE status='ACTIVE'", Integer.class)).isEqualTo(2);
    }

    @Test void deletingAndDeletedAccountsCannotBeRestoredAndMissingAccountIs404() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        Csrf admin = csrf(login("admin_one"));
        for (String status : new String[] {"DELETING", "DELETED"}) {
            String target = seed(status.toLowerCase() + "_student", "STUDENT", status);
            mvc.perform(change(target, admin, "ACTIVE", 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_STATE_CONFLICT"));
        }
        mvc.perform(change(UUID.randomUUID().toString(), admin, "DISABLED", 1))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertThat(auditCount()).isZero();
    }

    @Test void managementWritesRequireCsrfAndRejectPrivilegeInjectionOrUnsupportedStatus() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        String target = seed("target_student", "STUDENT", "ACTIVE");
        Csrf admin = csrf(login("admin_one"));
        mvc.perform(patch("/api/admin/users/" + target + "/status").session(admin.session())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\",\"expectedVersion\":1}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        for (Map<String, Object> body : java.util.List.<Map<String, Object>>of(
            Map.of("status", "DISABLED", "expectedVersion", 1, "role", "ADMIN"),
            Map.of("status", "DELETING", "expectedVersion", 1), Map.of("status", "DISABLED"),
            Map.of("status", "DISABLED", "expectedVersion", 0),
            Map.of("status", "DISABLED", "expectedVersion", 1.2),
            Map.of("status", "DISABLED", "expectedVersion", "1")
        )) {
            mvc.perform(patch("/api/admin/users/" + target + "/status").session(admin.session())
                    .header(admin.headerName(), admin.token()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(auditCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT row_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(1);
    }

    @Test void failureToWriteAuditRollsBackStatusAndSessionVersion() throws Exception {
        seed("admin_one", "ADMIN", "ACTIVE");
        String target = seed("target_student", "STUDENT", "ACTIVE");
        Csrf admin = csrf(login("admin_one"));
        jdbc.execute("ALTER TABLE account_audit_event ADD CONSTRAINT ck_test_no_disable CHECK (action <> 'DISABLE_USER')");
        try {
            mvc.perform(change(target, admin, "DISABLED", 1)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ACCOUNT_STORAGE_UNAVAILABLE"));
            assertThat(jdbc.queryForObject("SELECT status FROM account_user WHERE id=?", String.class, target)).isEqualTo("ACTIVE");
            assertThat(jdbc.queryForObject("SELECT row_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT auth_version FROM account_user WHERE id=?", Long.class, target)).isEqualTo(1);
            assertThat(auditCount()).isZero();
        } finally {
            jdbc.execute("ALTER TABLE account_audit_event DROP CONSTRAINT ck_test_no_disable");
        }
    }

    private int auditCount() { return jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_event", Integer.class); }
    private String seed(String username, String role, String status) {
        String id = UUID.randomUUID().toString();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
            INSERT INTO account_user (id, username, username_normalized, password_hash, role, status,
                auth_version, row_version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 1, 1, ?, ?)
            """, id, username, username, passwords.encode(PASSWORD), role, status, now, now);
        return id;
    }
    private MockHttpSession login(String username) throws Exception {
        Csrf token = csrf(null);
        MvcResult result = mvc.perform(post("/api/account/login").session(token.session()).header(token.headerName(), token.token())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
            .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    private Csrf csrf(MockHttpSession session) throws Exception {
        var request = get("/api/account/csrf");
        if (session != null) request.session(session);
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var data = json.readTree(result.getResponse().getContentAsString()).get("data");
        return new Csrf(data.get("token").asString(), data.get("headerName").asString(),
            (MockHttpSession) result.getRequest().getSession(false));
    }
    private MockHttpServletRequestBuilder change(String target, Csrf csrf, String state, long version) throws Exception {
        return patch("/api/admin/users/" + target + "/status").session(csrf.session()).header(csrf.headerName(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", state, "expectedVersion", version)));
    }
    private record Csrf(String token, String headerName, MockHttpSession session) { }
}
