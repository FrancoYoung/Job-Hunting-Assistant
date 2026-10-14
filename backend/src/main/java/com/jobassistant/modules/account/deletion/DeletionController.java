package com.jobassistant.modules.account.deletion;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@RestController
@RequestMapping("/api/admin")
public class DeletionController {
    private final DeletionService service;
    public DeletionController(DeletionService service) { this.service=service; }
    @GetMapping("/users/{userId}/deletion-preview")
    public ApiResponse<Preview> preview(@PathVariable String userId) { return ApiResponse.ok(service.preview(userId)); }
    @PostMapping("/users/{userId}/deletion-jobs")
    public ResponseEntity<ApiResponse<JobView>> submit(@PathVariable String userId,@RequestBody SubmitRequest request) {
        return ResponseEntity.accepted().body(new ApiResponse<>("OK","删除任务已受理",service.submit(userId,request.getConfirmationUsername(),request.getExpectedVersion())));
    }
    @GetMapping("/deletion-jobs/{jobId}")
    public ApiResponse<JobView> get(@PathVariable String jobId) { return ApiResponse.ok(service.get(jobId)); }
    @GetMapping("/deletion-jobs")
    public ApiResponse<JobPage> list(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(service.list(page,size));
    }
    @PostMapping("/deletion-jobs/{jobId}/retry")
    public ResponseEntity<ApiResponse<JobView>> retry(@PathVariable String jobId,@RequestBody EmptyRequest ignored) {
        return ResponseEntity.accepted().body(new ApiResponse<>("OK","删除任务已准备重试",service.retry(jobId)));
    }
    public static final class SubmitRequest {
        private String confirmationUsername;
        private Long expectedVersion;
        public String getConfirmationUsername() { return confirmationUsername; }
        public void setConfirmationUsername(String value) { confirmationUsername=value; }
        public Long getExpectedVersion() { return expectedVersion; }
        @JsonSetter("expectedVersion") public void readVersion(JsonNode value) {
            if (value==null||value.isNull()) { expectedVersion=null; return; }
            if (!value.isIntegralNumber()||!value.canConvertToLong()) throw new IllegalArgumentException("Account version must be an integer");
            expectedVersion=value.asLong();
        }
        @JsonAnySetter public void unknown(String ignored,Object value) { throw new IllegalArgumentException("Unknown deletion request field"); }
    }
    public static final class EmptyRequest {
        @JsonAnySetter public void unknown(String ignored,Object value) { throw new IllegalArgumentException("Unknown deletion request field"); }
    }
}
