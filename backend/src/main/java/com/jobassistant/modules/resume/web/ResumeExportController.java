package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.ExportModels.*;
import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/resume/v1/resumes/{resumeId}/exports")
public class ResumeExportController {
    private final ObjectProvider<ResumeExportApi> provider;
    public ResumeExportController(ObjectProvider<ResumeExportApi> provider){this.provider=provider;}
    private ResumeExportApi api(){var api=provider.getIfAvailable();if(api==null)throw new ModuleNotReadyException("resume");return api;}
    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ExportView> request(@PathVariable String resumeId,@RequestBody String json){
        ExportRequest request;
        try{request=ContractJson.read(json,ExportRequest.class);}catch(RuntimeException bad){throw new IllegalArgumentException("Invalid export request");}
        return ApiResponse.ok(api().request(resumeId,request));
    }
    @GetMapping public ApiResponse<List<ExportView>> list(@PathVariable String resumeId,@RequestParam String versionId,@RequestParam String revision){
        return ApiResponse.ok(api().list(resumeId,versionId,revision));
    }
    @PostMapping("/candidates/{taskId}") public ApiResponse<ExportView> candidate(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(api().candidate(resumeId,taskId));}
    @GetMapping("/{exportId}") public ApiResponse<ExportView> get(@PathVariable String resumeId,@PathVariable String exportId){return ApiResponse.ok(api().get(resumeId,exportId));}
    @GetMapping("/{exportId}/file") public ResponseEntity<byte[]> file(@PathVariable String resumeId,@PathVariable String exportId,@RequestParam(defaultValue="false")boolean download){
        var pdf=api().file(resumeId,exportId,download);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CACHE_CONTROL,"private, no-store, max-age=0").header(HttpHeaders.PRAGMA,"no-cache")
            .header("X-Content-Type-Options","nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION,(download?"attachment":"inline")+"; filename=\""+pdf.filename()+"\"")
            .body(pdf.bytes());
    }
}
