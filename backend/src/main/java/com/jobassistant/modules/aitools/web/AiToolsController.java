package com.jobassistant.modules.aitools.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/ai-tools")
public class AiToolsController {
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        // Keep the shared scaffold status contract; concrete local capabilities report through their own session endpoint.
        return ApiResponse.ok(new ModuleStatus("ai-tools", "E", "SCAFFOLD", List.of("LocalCopilot", "DeepSeekConfigurationRequired", "FactCheck", "LocalPhotos", "ResumeScoring")));
    }
}
