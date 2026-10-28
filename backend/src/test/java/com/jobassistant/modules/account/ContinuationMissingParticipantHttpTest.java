package com.jobassistant.modules.account;

import com.jobassistant.modules.account.continuation.domain.ContinuationRecords.Intent;
import com.jobassistant.modules.account.continuation.repository.JdbcContinuationRepository;
import com.jobassistant.modules.account.service.GuestIdentityService;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** No B/C beans: real HTTP must report the handoff gap without binding guests or persisting unchecked references. */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:continuation_missing;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.locations=classpath:db/migration/account",
    "account.deletion.worker-enabled=false","account.auth.max-attempts-per-minute=1000","account.auth.max-attempts-per-identity=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("account-test")
class ContinuationMissingParticipantHttpTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JdbcContinuationRepository store;
    @Autowired ObjectMapper json;
    private MockHttpSession session;
    private String csrfHeader,csrfToken;
    private Cookie cookie;

    @BeforeEach void prepareGuest() throws Exception {
        jdbc.update("DELETE FROM account_target_continuation");jdbc.update("DELETE FROM account_flow_intent");jdbc.update("DELETE FROM account_transfer_job");
        jdbc.update("DELETE FROM account_guest");jdbc.update("DELETE FROM account_user");
        csrf(null);
        MvcResult created=mvc.perform(write("/api/account/guest-session",Map.of())).andExpect(status().isOk()).andReturn();
        String pair=created.getResponse().getHeaders("Set-Cookie").stream().filter(v -> v.startsWith("JHA_GUEST=")).findFirst().orElseThrow().split(";",2)[0];
        cookie=new Cookie(GuestIdentityService.COOKIE_NAME,pair.substring(10));
    }
    @Test void capabilitiesArePublicAndDescribeOnlyActualRegisteredProviders() throws Exception {
        mvc.perform(get("/api/account/continuation/capabilities"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.profileReady").value(false))
            .andExpect(jsonPath("$.data.targetReady").value(false)).andExpect(jsonPath("$.data.ready").value(false));
    }
    @Test void creationWithoutProvidersDoesNotStoreUncheckedReferencesOrConsumeTheGuest() throws Exception {
        mvc.perform(write("/api/account/flow-intents",context()).cookie(cookie))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_NOT_READY"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_flow_intent",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM account_guest",String.class)).isEqualTo("ACTIVE");
        mvc.perform(get("/api/account/me").cookie(cookie)).andExpect(jsonPath("$.data.kind").value("GUEST"));
    }
    @Test void previouslyValidatedIntentCannotBindItsGuestWhenDependenciesAreNowMissing() throws Exception {
        // Test fixture representing a context validated by an earlier configured process; this bypass is not a production route.
        String guestId=jdbc.queryForObject("SELECT id FROM account_guest",String.class),intentId=UUID.randomUUID().toString();
        store.insertIntent(new Intent(intentId,"GUEST",guestId,null,"ResumeEditorPage","GENERATE_RESUME","draft-one","r1",
            "target-one","r1","岗位示例",1,null,Instant.now().plusSeconds(1800),Instant.now()));
        MvcResult registered=mvc.perform(write("/api/account/register",Map.of("username","provider_missing_owner","password","correct horse battery staple")).cookie(cookie))
            .andExpect(status().isCreated()).andReturn();
        csrf((MockHttpSession)registered.getRequest().getSession(false));
        mvc.perform(write("/api/account/flow-intents/"+intentId+"/claim",Map.of()).cookie(cookie))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_NOT_READY"));
        assertThat(jdbc.queryForObject("SELECT status FROM account_guest",String.class)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isZero();
        assertThat(store.intent(intentId,false).orElseThrow().userId()).isNull();
    }
    @Test void clientIdentityInjectionIsRejectedBeforeParticipantCalls() throws Exception {
        var body=new java.util.HashMap<String,Object>(context());body.put("guestId","another-guest");
        mvc.perform(write("/api/account/flow-intents",body).cookie(cookie))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_flow_intent",Integer.class)).isZero();
        mvc.perform(post("/api/account/flow-intents").cookie(cookie).contentType("application/json").content(json.writeValueAsString(context())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }
    @Test void unclaimedGuestTargetUpdateIsRejectedBeforeResolvingMissingProviders() throws Exception {
        String guestId=jdbc.queryForObject("SELECT id FROM account_guest",String.class),intentId=UUID.randomUUID().toString();
        store.insertIntent(new Intent(intentId,"GUEST",guestId,null,"ResumeEditorPage","GENERATE_RESUME","draft-one","r1",
            "target-one","r1","岗位示例",1,null,Instant.now().plusSeconds(1800),Instant.now()));
        MvcResult registered=mvc.perform(write("/api/account/register",Map.of("username","unclaimed_http_owner","password","correct horse battery staple")).cookie(cookie))
            .andExpect(status().isCreated()).andReturn();
        csrf((MockHttpSession)registered.getRequest().getSession(false));
        mvc.perform(patch("/api/account/flow-intents/"+intentId+"/target").session(session).cookie(cookie).header(csrfHeader,csrfToken)
                .contentType("application/json").content(json.writeValueAsString(Map.of("targetId","target-two","targetRevision","r2","expectedVersion",1))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INTENT_NOT_CLAIMED"));
        assertThat(store.intent(intentId,false).orElseThrow().userId()).isNull();
        assertThat(store.intent(intentId,false).orElseThrow().targetId()).isEqualTo("target-one");
        assertThat(store.intent(intentId,false).orElseThrow().contextVersion()).isEqualTo(1);
        assertThat(store.target(intentId,2)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM account_guest",String.class)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_transfer_job",Integer.class)).isZero();
    }
    @Test void bothTargetRequestsRejectVersionCoercionBeforeAnyMutation() throws Exception {
        MvcResult registered=mvc.perform(write("/api/account/register",Map.of("username","strict_version_owner","password","correct horse battery staple")))
            .andExpect(status().isCreated()).andReturn();
        String userId=json.readTree(registered.getResponse().getContentAsString()).get("data").get("user").get("userId").asString();
        csrf((MockHttpSession)registered.getRequest().getSession(false));
        String intentId=UUID.randomUUID().toString();
        store.insertIntent(new Intent(intentId,"USER",null,userId,"ResumeEditorPage","GENERATE_RESUME","draft-one","r1",
            "target-one","r1","岗位示例",1,null,Instant.now().plusSeconds(1800),Instant.now()));
        for(String version:new String[]{"1.9","\"1\"","9223372036854775808","null"}) {
            mvc.perform(post("/api/account/flow-intents/"+intentId+"/target-continuation").session(session).header(csrfHeader,csrfToken)
                    .contentType("application/json").content("{\"expectedVersion\":"+version+"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            mvc.perform(patch("/api/account/flow-intents/"+intentId+"/target").session(session).header(csrfHeader,csrfToken)
                    .contentType("application/json").content("{\"targetId\":\"target-two\",\"targetRevision\":\"r2\",\"expectedVersion\":"+version+"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(store.intent(intentId,false).orElseThrow().contextVersion()).isEqualTo(1);
        assertThat(store.target(intentId,1).orElseThrow().state()).isEqualTo("PENDING");
        assertThat(store.target(intentId,1).orElseThrow().attempts()).isZero();
        mvc.perform(write("/api/account/flow-intents/"+intentId+"/target-continuation",Map.of("expectedVersion",1)))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_NOT_READY"));
    }
    private Map<String,Object> context(){return Map.of("routeName","ResumeEditorPage","action","GENERATE_RESUME","draftId","draft-one","draftRevision","opaque/r1","targetId","target-one","targetRevision","opaque/r1");}
    private void csrf(MockHttpSession existing) throws Exception {
        var request=get("/api/account/csrf");if(existing!=null)request.session(existing);
        var result=mvc.perform(request).andExpect(status().isOk()).andReturn();session=(MockHttpSession)result.getRequest().getSession(false);
        var data=json.readTree(result.getResponse().getContentAsString()).get("data");csrfHeader=data.get("headerName").asString();csrfToken=data.get("token").asString();
    }
    private MockHttpServletRequestBuilder write(String path,Map<String,?> body) throws Exception {return post(path).session(session).header(csrfHeader,csrfToken).contentType("application/json").content(json.writeValueAsString(body));}
}
