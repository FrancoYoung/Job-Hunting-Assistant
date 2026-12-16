package com.jobassistant.modules.profile.web;

import com.jobassistant.modules.profile.service.PdfTextExtractor;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/profile/import-capabilities")
public class ProfileImportCapabilitiesController {
    private final ObjectProvider<PdfTextExtractor> extractors;
    private final Environment environment;
    public ProfileImportCapabilitiesController(ObjectProvider<PdfTextExtractor> extractors, Environment environment) {
        this.extractors = extractors; this.environment = environment;
    }
    public record Capabilities(boolean pdfUpload, int maxBytes, int maxPages, boolean aiParsing) { }
    @GetMapping public ApiResponse<Capabilities> read() {
        return ApiResponse.ok(new Capabilities(environment.acceptsProfiles(Profiles.of("mysql")) && extractors.getIfAvailable() != null,
            PdfTextExtractor.MAX_BYTES, PdfTextExtractor.MAX_PAGES,
            !environment.getProperty("profile.import.ai-key", environment.getProperty("DEEPSEEK_API_KEY", "")).isBlank()));
    }
}
