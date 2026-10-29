package com.jobassistant.modules.resume.web;

import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.AiCollaborationModels.*;
import com.jobassistant.modules.resume.service.ai.ResumeAiCollaborationService;
import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/resume/v1")
public class ResumeAiController {
    private final ObjectProvider<ResumeAiCollaborationService> services;
    public ResumeAiController(ObjectProvider<ResumeAiCollaborationService> services){this.services=services;}
    private ResumeAiCollaborationService service(){var s=services.getIfAvailable();if(s==null)throw new ModuleNotReadyException("resume");return s;}
    private static <T>T read(String json,Class<T> type){try{return ContractJson.read(json,type);}catch(RuntimeException invalid){throw new IllegalArgumentException("Invalid AI request");}}
    @GetMapping("/ai-capabilities") public ApiResponse<Capabilities> capabilities(){return ApiResponse.ok(service().capabilities());}
    @PostMapping(value="/resumes/{resumeId}/candidates",consumes="application/json") public ApiResponse<CandidateView> requestCandidate(@PathVariable String resumeId,@RequestBody String body){return ApiResponse.ok(service().requestCandidate(resumeId,read(body,CandidateRequest.class)));}
    @GetMapping("/resumes/{resumeId}/candidates/{taskId}") public ApiResponse<CandidateView> candidate(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(service().candidate(resumeId,taskId));}
    @PostMapping(value="/resumes/{resumeId}/scores",consumes="application/json") public ApiResponse<ScoreView> requestScore(@PathVariable String resumeId,@RequestBody String body){return ApiResponse.ok(service().requestScore(resumeId,read(body,ScoreRequest.class)));}
    @GetMapping("/resumes/{resumeId}/scores/{taskId}") public ApiResponse<ScoreView> score(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(service().score(resumeId,taskId));}
    @GetMapping("/resumes/{resumeId}/candidates/{taskId}/notification") public ApiResponse<NotificationView> notification(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(service().notification(resumeId,taskId));}
    @PostMapping("/resumes/{resumeId}/candidates/{taskId}/notification/retry") public ApiResponse<NotificationView> retry(@PathVariable String resumeId,@PathVariable String taskId){return ApiResponse.ok(service().retryNotification(resumeId,taskId));}
}
