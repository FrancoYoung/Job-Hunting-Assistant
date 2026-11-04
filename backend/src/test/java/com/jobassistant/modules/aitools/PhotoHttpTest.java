package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.HivisionPhotoClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.nio.file.Path;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AiToolsHttpTest
class PhotoHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean HivisionPhotoClient client;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry properties) {
        properties.add("photo.storage-directory", () -> Path.of("target", "photo-tests", UUID.randomUUID().toString()).toString());
    }

    @Test void csrfIsRequiredForMutationsAndSessionReturnsToken() throws Exception {
        mvc.perform(get("/api/ai-tools/photos/session").session(AccountTestLogin.register(mvc))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.csrfToken").isNotEmpty()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/ai-tools/photos").contentType("image/jpeg").content(PhotoServiceTest.image(500, 600, Color.WHITE)))
            .andExpect(status().isForbidden());
    }

    @Test void browserSessionOwnsUploadPreviewSaveAndDeletion() throws Exception {
        when(client.generate(any(), anyInt(), anyInt(), anyString(), anyInt())).thenReturn(PhotoServiceTest.image(295, 413, Color.BLUE));
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        String body = mvc.perform(post("/api/ai-tools/photos").session(alice).with(csrf()).contentType("image/jpeg")
            .content(PhotoServiceTest.image(500, 600, Color.WHITE))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.preview").isEmpty()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(body).path("data").path("id").asText();
        String root = "/api/ai-tools/photos/" + id;
        mvc.perform(get(root + "/images/original").session(bob)).andExpect(status().isNotFound());
        mvc.perform(delete(root).session(bob).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(root + "/generate").session(alice).with(csrf()).contentType("application/json")
            .content("{\"size\":\"one-inch\",\"background\":\"438EDB\",\"beauty\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.preview.width").value(295))
            .andExpect(jsonPath("$.data.saved").isEmpty());
        mvc.perform(post(root + "/save").session(alice).with(csrf())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.saved.width").value(295));
        mvc.perform(delete(root + "/original").session(alice).with(csrf())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.originalAvailable").value(false));
        mvc.perform(get(root + "/images/saved?download=true").session(alice)).andExpect(status().isOk())
            .andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(root + "/images/original").session(alice)).andExpect(status().isNotFound());
        mvc.perform(delete(root).session(alice).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(root + "/images/saved").session(alice)).andExpect(status().isNotFound());
    }

    @Test void editorEndpointsRequireOwnerAndCsrf() throws Exception {
        var alice = AccountTestLogin.register(mvc); var bob = AccountTestLogin.register(mvc);
        String body = mvc.perform(post("/api/ai-tools/photos").session(alice).with(csrf()).contentType("image/jpeg")
            .content(PhotoServiceTest.image(500, 600, Color.WHITE))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String root = "/api/ai-tools/photos/" + mapper.readTree(body).path("data").path("id").asText();
        mvc.perform(post(root + "/editor").session(alice)).andExpect(status().isForbidden());
        mvc.perform(post(root + "/editor").session(bob).with(csrf())).andExpect(status().isNotFound());
        String edit = "{\"size\":\"one-inch\",\"background\":\"FFFFFF\",\"outfit\":\"dark-suit\",\"scale\":100,\"x\":0,\"y\":0,\"rotation\":0,\"collar\":50,\"feather\":1,\"edits\":[],\"crop\":{\"x\":0,\"y\":0,\"width\":300,\"height\":420}}";
        mvc.perform(post(root + "/editor/render").session(bob).with(csrf()).contentType("application/json").content(edit))
            .andExpect(status().isNotFound());
        mvc.perform(post(root + "/editor/render").session(alice).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(client);
    }
}
