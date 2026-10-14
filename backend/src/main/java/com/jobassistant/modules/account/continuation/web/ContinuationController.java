package com.jobassistant.modules.account.continuation.web;

import com.jobassistant.modules.account.continuation.service.ContinuationService;
import com.jobassistant.modules.account.continuation.web.ContinuationViews.*;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account")
public class ContinuationController {
    private final ContinuationService continuations;
    public ContinuationController(ContinuationService continuations) { this.continuations=continuations; }
    @GetMapping("/continuation/capabilities") public ApiResponse<Capabilities> capabilities() { return ApiResponse.ok(continuations.capabilities()); }
    @PostMapping("/flow-intents") public ResponseEntity<ApiResponse<IntentView>> create(@RequestBody ContinuationRequests.Create body) {
        return ResponseEntity.status(201).body(ApiResponse.ok(continuations.create(body.getRouteName(),body.getAction(),body.getDraftId(),body.getDraftRevision(),body.getTargetId(),body.getTargetRevision())));
    }
    @GetMapping("/flow-intents/{id}") public ApiResponse<IntentView> read(@PathVariable String id,HttpServletRequest request) { return ApiResponse.ok(continuations.read(id,request)); }
    @PostMapping("/flow-intents/{id}/claim") public ApiResponse<IntentView> claim(@PathVariable String id,@RequestBody ContinuationRequests.Strict body,HttpServletRequest request,HttpServletResponse response) { return ApiResponse.ok(continuations.claim(id,request,response)); }
    @PostMapping("/flow-intents/{id}/target-continuation") public ResponseEntity<ApiResponse<IntentView>> target(@PathVariable String id,@RequestBody ContinuationRequests.Version body,HttpServletRequest request) { return ResponseEntity.accepted().body(ApiResponse.ok(continuations.continueTarget(id,version(body),request))); }
    @PatchMapping("/flow-intents/{id}/target") public ApiResponse<IntentView> targetUpdate(@PathVariable String id,@RequestBody ContinuationRequests.UpdateTarget body,HttpServletRequest request) { return ApiResponse.ok(continuations.updateTarget(id,body.getTargetId(),body.getTargetRevision(),version(body),request)); }
    @GetMapping("/transfers/{id}") public ApiResponse<TransferView> transfer(@PathVariable String id) { return ApiResponse.ok(continuations.transfer(id)); }
    @PostMapping("/transfers/{id}/inspect") public ApiResponse<TransferView> inspect(@PathVariable String id,@RequestBody ContinuationRequests.Strict body) { return ApiResponse.ok(continuations.inspect(id)); }
    @PostMapping("/transfers/{id}/apply") public ResponseEntity<ApiResponse<TransferView>> apply(@PathVariable String id,@RequestBody ContinuationRequests.Apply body) { return ResponseEntity.accepted().body(ApiResponse.ok(continuations.apply(id,body.getInspectionId(),body.getResolutionToken()))); }
    @PostMapping("/transfers/{id}/retry") public ResponseEntity<ApiResponse<TransferView>> retry(@PathVariable String id,@RequestBody ContinuationRequests.Strict body) { return ResponseEntity.accepted().body(ApiResponse.ok(continuations.retry(id))); }
    private static long version(ContinuationRequests.Version body) { if(body.getExpectedVersion()==null||body.getExpectedVersion()<1) throw AccountException.invalidFields(Map.of("expectedVersion","需要正整数版本")); return body.getExpectedVersion(); }
}
