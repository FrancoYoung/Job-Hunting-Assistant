package com.jobassistant.modules.resume.web;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.MutationReceipt;
import com.jobassistant.modules.resume.service.ResumePhotoService;
import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/resume/v1/resumes/{resumeId}")
public class ResumePhotoController {
    private final ObjectProvider<ResumePhotoService> services;
    public ResumePhotoController(ObjectProvider<ResumePhotoService> services){this.services=services;}
    private ResumePhotoService service(){var s=services.getIfAvailable();if(s==null)throw new ModuleNotReadyException("resume");return s;}
    @GetMapping("/photo-options") public ApiResponse<PhotoModels.Options> options(@PathVariable String resumeId){return ApiResponse.ok(service().options(resumeId));}
    @GetMapping("/photo-options/{assetId}/file") public ResponseEntity<byte[]> preview(@PathVariable String resumeId,@PathVariable String assetId,@RequestParam String sha256){
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).header(HttpHeaders.CACHE_CONTROL,"private, no-store, max-age=0")
            .header("X-Content-Type-Options","nosniff").body(service().preview(resumeId,assetId,sha256));
    }
    @PostMapping(value="/photo",consumes="application/json") public ApiResponse<MutationReceipt> apply(@PathVariable String resumeId,@RequestBody String body){
        PhotoModels.Apply request;try{request=ContractJson.read(body,PhotoModels.Apply.class);}catch(RuntimeException invalid){throw new IllegalArgumentException("Invalid photo command");}
        return ApiResponse.ok(service().apply(resumeId,request));
    }
}
