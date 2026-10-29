package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.api.v1.GenerationModels;
import com.jobassistant.modules.resume.service.ResumeGenerationService;
import com.jobassistant.modules.resume.service.generation.GenerationPipeline;
import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/resume/v1")
public class GenerationController {
    private final ObjectProvider<ResumeGenerationService> service;
    public GenerationController(ObjectProvider<ResumeGenerationService> service){this.service=service;}
    private ResumeGenerationService service(){var value=service.getIfAvailable();if(value==null)throw new ModuleNotReadyException("resume");return value;}
    @GetMapping("/generation-capabilities") public ApiResponse<GenerationPipeline.Capabilities> capabilities(){return ApiResponse.ok(service().capabilities());}
    @PostMapping(value="/resumes/{resumeId}/generations",consumes="application/json")
    public ApiResponse<GenerationModels.View> generate(@PathVariable String resumeId,@RequestBody String body){
        final GenerationModels.Request request;
        try{request=ContractJson.read(body,GenerationModels.Request.class);}
        catch(RuntimeException malformed){throw new IllegalArgumentException("Invalid generation request");}
        return ApiResponse.ok(service().request(resumeId,request));
    }
    @GetMapping("/resumes/{resumeId}/generations/{taskId}") public ApiResponse<GenerationModels.View> get(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(service().get(resumeId,taskId));}
}
