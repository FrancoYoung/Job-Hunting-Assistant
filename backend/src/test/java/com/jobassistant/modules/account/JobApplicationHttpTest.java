package com.jobassistant.modules.account;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:job_applications;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account", "account.deletion.worker-enabled=false"
})
@ActiveProfiles("account-test")
@AutoConfigureMockMvc
class JobApplicationHttpTest {
    private static final String BASE = "/api/account/applications";
    private static final String REQUEST_ID = UUID.randomUUID().toString();
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM account_job_application");
        jdbc.update("DELETE FROM account_guest");
        jdbc.update("DELETE FROM account_user");
    }

    @Test
    void authenticatedOwnerCanScheduleRescheduleAndRemoveAnApplication() throws Exception {
        var owner = register("private_student");
        var record = create(owner, details());
        String id = record.path("id").asString();
        assertThat(record.propertyNames()).containsExactlyInAnyOrder(
            "id", "company", "position", "stage", "note", "nextAt", "createdAt", "updatedAt", "version");
        assertThat(record.path("version").asInt()).isEqualTo(1);
        assertThat(record.path("nextAt").asString()).isEqualTo("2027-01-02T00:30:00Z");
        mvc.perform(get(BASE).session(owner.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value(id))
            .andExpect(jsonPath("$.data[0].company").value("示例公司"))
            .andExpect(jsonPath("$.data[0].note").value("笔试\n线上面试"));

        var change = editBody();
        change.put("nextAt", null);
        change.put("stage", "OFFER");
        write(owner, put(BASE + "/" + id), change).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.nextAt").isEmpty())
            .andExpect(jsonPath("$.data.stage").value("OFFER")).andExpect(jsonPath("$.data.version").value(2));
        write(owner, put(BASE + "/" + id), change).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        remove(owner, id, "1").andExpect(status().isConflict());
        remove(owner, id, "2").andExpect(status().isOk()).andExpect(jsonPath("$.data.deleted").value(true));
        mvc.perform(get(BASE).session(owner.session())).andExpect(jsonPath("$.data").isEmpty());
        remove(owner, id, "2").andExpect(status().isNotFound());
        write(owner, post(BASE), details()).andExpect(status().isConflict());
        assertThat(jdbc.queryForMap("""
            SELECT company, position_name, stage, next_at_ms, note, request_hash
              FROM account_job_application WHERE id = ?
            """, id).values()).allMatch(value -> value == null);
    }

    @Test
    void concurrentRetriesCreateOneRecordAndNeverOverwriteALaterEdit() throws Exception {
        var owner = register("parallel_student");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<JsonNode> attempt = () -> {
                start.await(5, TimeUnit.SECONDS);
                return create(owner, details());
            };
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            start.countDown();
            var initial = a.get(10, TimeUnit.SECONDS);
            assertThat(b.get(10, TimeUnit.SECONDS)).isEqualTo(initial);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_job_application", Integer.class)).isOne();

            var change = editBody();
            change.put("note", "新备注");
            write(owner, put(BASE + "/" + initial.path("id").asString()), change).andExpect(status().isOk());
            assertThat(create(owner, details()).path("note").asString()).isEqualTo("新备注");
            var different = details();
            different.put("position", "其他岗位");
            write(owner, post(BASE), different).andExpect(status().isConflict());
        }
    }

    @Test
    void queriesAndMutationsAreOwnerScopedEvenWhenRequestIdsAreShared() throws Exception {
        var first = register("owner_one");
        var second = register("owner_two");
        String id = create(first, details()).path("id").asString();
        mvc.perform(get(BASE).session(second.session())).andExpect(jsonPath("$.data").isEmpty());
        write(second, put(BASE + "/" + id), editBody()).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        remove(second, id, "1").andExpect(status().isNotFound());
        assertThat(create(second, details()).path("id").asString()).isNotEqualTo(id);
        mvc.perform(get(BASE).session(first.session())).andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].version").value(1));
        jdbc.update("UPDATE account_user SET status='DISABLED' WHERE username='owner_one'");
        write(first, put(BASE + "/" + id), editBody()).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void anonymousGuestAndMissingCsrfRequestsAreRejected() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        var anon = csrf(new MockHttpSession());
        var guest = write(anon, post("/api/account/guest-session"), Map.of()).andExpect(status().isOk())
            .andReturn().getResponse().getCookie("JHA_GUEST");
        assertThat(guest).isNotNull();
        write(anon, post(BASE).cookie(guest), details()).andExpect(status().isUnauthorized());
        var owner = register("csrf_student");
        mvc.perform(post(BASE).session(owner.session()).contentType("application/json").content(json.writeValueAsString(details())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(delete(BASE + "/missing").session(owner.session()).param("expectedVersion", "1"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_job_application", Integer.class)).isZero();
    }

    @Test
    void badFieldsAndVersionsCannotChangeSavedRecords() throws Exception {
        var owner = register("validation_student");
        Map<String, Object> invalid = Map.of("ownerId", "other", "userId", "other", "expectedVersion", 1,
            "stage", "HIDDEN", "company", "  ", "position", "字".repeat(101), "note", "x".repeat(1001),
            "nextAt", "2027-02-29T15:00:00Z", "requestId", "invalid");
        for (var field : invalid.entrySet()) {
            var body = details();
            body.put(field.getKey(), field.getValue());
            write(owner, post(BASE), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (Object value : new Object[] {"2027-01-01T12:00", 123, true}) {
            var body = details();
            body.put("nextAt", value);
            write(owner, post(BASE), body).andExpect(status().isBadRequest());
        }
        String id = create(owner, details()).path("id").asString();
        for (Object version : new Object[] {null, 0, 1.9, "1", new java.math.BigInteger("9223372036854775808")}) {
            var body = editBody();
            body.put("expectedVersion", version);
            write(owner, put(BASE + "/" + id), body).andExpect(status().isBadRequest());
        }
        for (String version : new String[] {"", "0", "1.9", "9223372036854775808"}) {
            remove(owner, id, version).andExpect(status().isBadRequest());
        }
        mvc.perform(get(BASE).session(owner.session())).andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].version").value(1));
    }

    private Map<String, Object> details() {
        return new LinkedHashMap<>(Map.of(
            "company", " 示例公司 ", "position", "前端开发", "stage", "INTERVIEW",
            "nextAt", "2027-01-02T08:30:00+08:00", "note", "笔试\n线上面试", "requestId", REQUEST_ID
        ));
    }

    private Map<String, Object> editBody() {
        var body = details();
        body.remove("requestId");
        body.put("expectedVersion", 1);
        return body;
    }

    private JsonNode create(Session owner, Map<String, Object> body) throws Exception {
        var response = write(owner, post(BASE), body).andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).path("data");
    }

    private ResultActions remove(Session owner, String id, String expectedVersion) throws Exception {
        return mvc.perform(delete(BASE + "/" + id).session(owner.session()).header(owner.header(), owner.token())
            .param("expectedVersion", expectedVersion));
    }

    private ResultActions write(Session owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.session(owner.session()).header(owner.header(), owner.token())
            .contentType("application/json").content(json.writeValueAsString(body)));
    }

    private Session register(String username) throws Exception {
        var result = write(csrf(new MockHttpSession()), post("/api/account/register"),
            Map.of("username", username, "password", "fictional application passphrase"))
            .andExpect(status().isCreated()).andReturn();
        return csrf((MockHttpSession) result.getRequest().getSession());
    }

    private Session csrf(MockHttpSession session) throws Exception {
        var response = mvc.perform(get("/api/account/csrf").session(session)).andExpect(status().isOk())
            .andReturn().getResponse();
        var data = json.readTree(response.getContentAsString()).path("data");
        return new Session(session, data.path("headerName").asString(), data.path("token").asString());
    }

    private record Session(MockHttpSession session, String header, String token) { }
}
