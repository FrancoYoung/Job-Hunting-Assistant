package com.jobassistant.modules.profile.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("profile", "B", "SCAFFOLD", List.of("ProfileService", "PdfImportService", "GuestMigrationService", "PreferenceService")));
    }
}
