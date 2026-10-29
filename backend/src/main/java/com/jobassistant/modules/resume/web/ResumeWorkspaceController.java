package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.api.v1.CandidateEnvelope;
import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.api.v1.ResumeWorkspaceApi;
import com.jobassistant.modules.resume.api.v1.SavedResumeRevision;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.shared.api.ApiResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

/** D's browser boundary. Identity and resource ownership are resolved by the service. */
@RestController
@RequestMapping(value = "/api/resume/v1/resumes", produces = MediaType.APPLICATION_JSON_VALUE)
public class ResumeWorkspaceController {
    static final int MAX_BODY_BYTES = 512 * 1024;
    private final ResumeWorkspaceApi workspace;

    public ResumeWorkspaceController(ResumeWorkspaceApi workspace) { this.workspace = workspace; }

    @GetMapping
    public ApiResponse<List<ResumeSummary>> list() { return ApiResponse.ok(workspace.list()); }

    @GetMapping("/{resumeId}")
    public ApiResponse<ResumeView> get(@PathVariable String resumeId) {
        return ApiResponse.ok(workspace.get(resumeId));
    }

    @GetMapping("/{resumeId}/versions")
    public ApiResponse<List<VersionSummary>> versions(@PathVariable String resumeId) {
        return ApiResponse.ok(workspace.versions(resumeId));
    }

    @GetMapping("/{resumeId}/versions/{versionId}")
    public ApiResponse<SavedResumeRevision> revision(@PathVariable String resumeId, @PathVariable String versionId,
            @RequestParam(name = "revision", required = false) String revision) {
        return ApiResponse.ok(workspace.revision(resumeId, versionId, revision));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<MutationReceipt> create(@RequestBody String body) {
        return ApiResponse.ok(workspace.create(read(body, CreateRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/rename", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> rename(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.rename(resumeId, read(body, RenameRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/save", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> save(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.save(resumeId, read(body, SaveRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/copy", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> copy(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.copy(resumeId, read(body, CopyRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/restore", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> restore(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.restore(resumeId, read(body, RestoreRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/delete", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> delete(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.delete(resumeId, read(body, DeleteRequest.class)));
    }

    @GetMapping("/{resumeId}/tasks/{taskId}")
    public ApiResponse<TaskView> task(@PathVariable String resumeId, @PathVariable String taskId) {
        return ApiResponse.ok(workspace.task(resumeId, taskId));
    }

    @PostMapping(value = "/{resumeId}/candidates/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MutationReceipt> confirm(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.confirm(resumeId, read(body, CandidateEnvelope.ConfirmRequest.class)));
    }

    @PostMapping(value = "/{resumeId}/candidates/abandon", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<TaskView> abandon(@PathVariable String resumeId, @RequestBody String body) {
        return ApiResponse.ok(workspace.abandon(resumeId, read(body, CandidateEnvelope.ConfirmRequest.class)));
    }

    private static <T> T read(String body, Class<T> type) {
        if (body == null) throw invalid();
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES)
            throw new ResumeException(413, "REQUEST_TOO_LARGE", "请求内容过大，请精简后重试");
        try { return ContractJson.read(body, type); }
        catch (RuntimeException malformed) { throw invalid(); }
    }

    private static ResumeException invalid() {
        return new ResumeException(400, "INVALID_CONTENT", "请求格式或字段不合法，请检查后重试");
    }
}
