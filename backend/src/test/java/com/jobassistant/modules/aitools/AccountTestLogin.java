package com.jobassistant.modules.aitools;

import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import java.util.UUID;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

final class AccountTestLogin {
    static MockHttpSession loginAgain(MockMvc mvc, MockHttpSession original) throws Exception {
        var json = new tools.jackson.databind.ObjectMapper();
        var identity = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/account/me").session(original)).andExpect(status().isOk()).andReturn();
        String username = json.readTree(identity.getResponse().getContentAsString()).path("data").path("user").path("username").asText();
        var response = mvc.perform(post("/api/account/login").session(new MockHttpSession()).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("username", username, "password", "correct horse battery staple"))))
            .andExpect(status().isOk()).andReturn();
        return (MockHttpSession)response.getRequest().getSession(false);
    }
    static MockHttpSession register(MockMvc mvc) throws Exception {
        var response = mvc.perform(post("/api/account/register").session(new MockHttpSession()).with(csrf())
            .contentType("application/json").content("{\"username\":\"e_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20)
                + "\",\"password\":\"correct horse battery staple\"}"))
            .andExpect(status().isCreated()).andReturn();
        return (MockHttpSession)response.getRequest().getSession(false);
    }
}
