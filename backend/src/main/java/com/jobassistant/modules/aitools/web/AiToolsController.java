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
        return ApiResponse.ok(new ModuleStatus("ai-tools", "E", "SCAFFOLD", List.of("AiToolsService", "ChatService", "FactCheckService", "ScoringService", "PhotoService")));
    }
}
