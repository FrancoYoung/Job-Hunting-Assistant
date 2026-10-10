package com.jobassistant.modules.resume.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/resume")
public class ResumeController {
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("resume", "D", "SCAFFOLD", List.of("ResumeService", "ResumeGenerationService", "ResumeVersionService", "PdfExportService")));
    }
}
