package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.ResumeWorkspaceApi;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.modules.resume.service.UnavailableResumeWorkspace;
import com.jobassistant.modules.resume.web.ResumeWorkspaceController;
import com.jobassistant.modules.resume.web.ResumeWorkspaceExceptionHandler;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP decoding only; identity/transaction acceptance uses the separate MySQL suite. */
class ResumeWorkspaceControllerTest {
    private static final String ROOT = "/api/resume/v1/resumes";
    private MockMvc mvc;
    private final List<String> calls = new ArrayList<>();
    private final List<Object[]> arguments = new ArrayList<>();
    private RuntimeException failure;

    @BeforeEach void setup() {
        calls.clear(); arguments.clear(); failure = null;
        ResumeWorkspaceApi api = (ResumeWorkspaceApi) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {ResumeWorkspaceApi.class}, (proxy, method, args) -> {
                calls.add(method.getName()); arguments.add(args);
                if (failure != null) throw failure;
                if (method.getName().equals("create")) return new MutationReceipt(
                    ((CreateRequest) args[0]).operationId(), "CREATE", "resume-1", null, null, null, Instant.EPOCH);
                return null;
            });
        mvc = MockMvcBuilders.standaloneSetup(new ResumeWorkspaceController(api))
            .setControllerAdvice(new ResumeWorkspaceExceptionHandler()).build();
    }

    @Test void createPreservesChineseAndReturnsCreatedReceipt() throws Exception {
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON)
                .content("{\"operationId\":\"op-1\",\"title\":\"第一份简历\"}".getBytes(StandardCharsets.UTF_8)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("OK"))
            .andExpect(jsonPath("$.data.resumeId").value("resume-1"));
        assertThat(calls).containsExactly("create");
        assertThat(arguments.getFirst()[0]).isEqualTo(new CreateRequest("op-1", "第一份简历"));
    }

    @Test void strictDecodeRejectsMissingUnknownDuplicateNullAndCoercedFields() throws Exception {
        for (String body : List.of("", "null", "[]", "{", "{}",
                "{\"operationId\":\"op-1\",\"title\":1}",
                "{\"operationId\":\"op-1\",\"title\":null}",
                "{\"operationId\":\"op-1\",\"title\":\"x\",\"ownerUserId\":\"another-user\"}",
                "{\"operationId\":\"op-1\",\"title\":\"x\",\"title\":\"y\"}",
                "{\"operationId\":\"op-1\",\"title\":\"x\"}{}")) {
            mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"))
                .andExpect(jsonPath("$.data").isEmpty());
        }
        assertThat(calls).isEmpty();
    }

    @Test void byteLimitRejectsMultibyteBodyBeforeCallingBusinessCode() throws Exception {
        String body = "{\"operationId\":\"op-1\",\"title\":\"" + "中".repeat(180_000) + "\"}";
        assertThat(body.length()).isLessThan(512 * 1024);
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8)))
            .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("REQUEST_TOO_LARGE"));
        assertThat(calls).isEmpty();
    }

    @Test void confirmationCannotSupplyTrustedCandidateContentOrValidation() throws Exception {
        for (String operation : List.of("confirm", "abandon")) {
            mvc.perform(post(ROOT + "/resume-1/candidates/" + operation).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"taskId\":\"task-1\",\"validated\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"));
        }
        assertThat(calls).isEmpty();
        mvc.perform(post(ROOT + "/resume-1/candidates/confirm").contentType(MediaType.APPLICATION_JSON)
            .content("{\"taskId\":\"task-1\"}")).andExpect(status().isOk());
        assertThat(calls).containsExactly("confirm");
    }

    @Test void exactRevisionIsForwardedAndTaskPublicationHasNoBrowserRoute() throws Exception {
        mvc.perform(get(ROOT + "/resume-1/versions/version-1").param("revision", "rev-2"))
            .andExpect(status().isOk());
        assertThat(arguments.getFirst()).containsExactly("resume-1", "version-1", "rev-2");
        for (String suffix : List.of("start-task", "publish-candidate", "require-active-task")) {
            mvc.perform(post(ROOT + "/resume-1/" + suffix).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        }
        assertThat(calls).containsExactly("revision");
    }

    @Test void knownConflictPreservesStatusAndStorageFailureDoesNotLeakDetails() throws Exception {
        failure = ResumeException.conflict();
        mvc.perform(get(ROOT + "/resume-1")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        failure = new DataIntegrityViolationException("SQL private-resume-body /private/storage/file");
        String response = mvc.perform(get(ROOT + "/resume-1")).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("STORAGE_UNAVAILABLE"))
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(response).doesNotContain("SQL", "private-resume-body", "/private/storage/file");
    }

    @Test void unavailableLocalWorkspaceNeverReturnsSuccessfulEmptyData() {
        ResumeWorkspaceApi unavailable = new UnavailableResumeWorkspace();
        assertThatThrownBy(unavailable::list).isInstanceOf(ModuleNotReadyException.class);
        assertThatThrownBy(() -> unavailable.create(new CreateRequest("op-1", "简历")))
            .isInstanceOf(ModuleNotReadyException.class);
        assertThatThrownBy(() -> unavailable.startTask("resume-1",
            new StartTaskRequest("op-2", TaskKind.EXPORT, null, null)))
            .isInstanceOf(ModuleNotReadyException.class);
    }
}
