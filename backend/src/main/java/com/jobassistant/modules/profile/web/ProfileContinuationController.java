package com.jobassistant.modules.profile.web;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.api.ProfileContinuationModels.*;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.modules.profile.service.ProfileException;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController @RequestMapping("/api/profile")
public class ProfileContinuationController {
    private final ProfileContinuationService service;
    public ProfileContinuationController(ProfileContinuationService service) { this.service=service; }
    @GetMapping("/guest-draft") public ApiResponse<ProfileDocument> read() { return ApiResponse.ok(service.readDraft()); }
    @PutMapping("/guest-draft") public ApiResponse<ProfileDocument> save(@Valid @RequestBody SaveDraft request) { return ApiResponse.ok(service.saveDraft(request)); }
    @PostMapping("/guest-draft/login-receipt") public ApiResponse<ReceiptResult> receipt(@Valid @RequestBody ReceiptRequest request) { return ApiResponse.ok(service.issueReceipt(request)); }
    @PostMapping("/continuation/claim") public ApiResponse<Review> claim(@Valid @RequestBody ClaimRequest request) { return ApiResponse.ok(service.claimReceipt(request.receipt())); }
    @GetMapping("/continuations") public ApiResponse<List<TransferSummary>> pending() { return ApiResponse.ok(service.pending()); }
    @GetMapping("/continuation/{id}") public ApiResponse<Review> review(@PathVariable String id) { return ApiResponse.ok(service.review(id)); }
    @PostMapping("/continuation/{id}/inspect") public ApiResponse<Review> inspect(@PathVariable String id) { return ApiResponse.ok(service.reinspect(id)); }
    @PostMapping("/continuation/{id}/resolution") public ApiResponse<ResolutionResult> resolution(@PathVariable String id,@Valid @RequestBody ResolutionRequest request) { return ApiResponse.ok(service.resolve(id,request)); }
    @PostMapping("/continuation/{id}/apply") public ApiResponse<Review> apply(@PathVariable String id,@Valid @RequestBody ApplyRequest request) { return ApiResponse.ok(service.applyIndependent(id,request)); }
    @ExceptionHandler(ProfileException.class) public ResponseEntity<ApiResponse<Void>> error(ProfileException error) { return ResponseEntity.status(error.status()).body(ApiResponse.error(error.code(),error.getMessage())); }
    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception error) { return ResponseEntity.badRequest().body(ApiResponse.error("PROFILE_INVALID","资料接续请求格式无效。")); }
}
