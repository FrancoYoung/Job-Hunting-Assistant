package com.jobassistant.modules.account;

import com.jobassistant.modules.account.service.GuestIdentityService;
import jakarta.servlet.http.Cookie;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GuestLocalHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void guestCreationWithoutPersistenceReturnsNotImplementedRatherThanSuccess() throws Exception {
        var csrf = mvc.perform(get("/api/account/csrf")).andExpect(status().isOk()).andReturn();
        var data = json.readTree(csrf.getResponse().getContentAsString()).get("data");
        mvc.perform(post("/api/account/guest-session").session((MockHttpSession) csrf.getRequest().getSession(false))
                .header(data.get("headerName").asString(), data.get("token").asString()).contentType("application/json").content("{}"))
            .andExpect(status().is(501)).andExpect(jsonPath("$.code").value("NOT_IMPLEMENTED"));
    }

    @Test void aPresentedBearerDoesNotInventGuestIdentityButDiagnosticsAndCsrfStillWork() throws Exception {
        Cookie cookie = new Cookie(GuestIdentityService.COOKIE_NAME,
            Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));
        mvc.perform(get("/api/account/me").cookie(cookie))
            .andExpect(status().is(501)).andExpect(jsonPath("$.code").value("NOT_IMPLEMENTED"));
        mvc.perform(get("/api/account/csrf").cookie(cookie)).andExpect(status().isOk());
        mvc.perform(get("/api/health").cookie(cookie)).andExpect(status().isOk());
        mvc.perform(get("/api/account/status").cookie(cookie)).andExpect(status().isOk());
        mvc.perform(get("/api/account/continuation/capabilities").cookie(cookie))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(false));
    }
}
