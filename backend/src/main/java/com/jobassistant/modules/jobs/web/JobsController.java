package com.jobassistant.modules.jobs.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/jobs")
public class JobsController {
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("jobs", "C", "SCAFFOLD", List.of("JobsService", "JdParserService", "MatchingService", "RecruitmentService")));
    }
}
