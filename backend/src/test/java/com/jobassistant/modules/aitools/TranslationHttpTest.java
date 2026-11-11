package com.jobassistant.modules.aitools;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AiToolsHttpTest
class TranslationHttpTest {
    @Autowired MockMvc mvc;
    final String input = "{\"text\":\"示例\",\"sourceLanguage\":\"zh-CN\",\"targetLanguage\":\"en\",\"externalProcessingConsent\":true}";
    @Test void authenticationCsrfValidationAndUnavailableModelAreHonest() throws Exception {
        var account = AccountTestLogin.register(mvc);
        mvc.perform(post("/api/ai-tools/translation").with(csrf()).contentType("application/json").content(input)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/ai-tools/translation").session(account).contentType("application/json").content(input)).andExpect(status().isForbidden());
        mvc.perform(post("/api/ai-tools/translation").session(account).with(csrf()).contentType("application/json").content(input))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"))
            .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/ai-tools/translation").session(account).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TRANSLATION_INVALID"));
        mvc.perform(post("/api/ai-tools/translation").session(account).with(csrf()).contentType("application/json").content("{"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTEXT"));
    }
}
