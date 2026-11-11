package com.jobassistant.modules.aitools.web;

import com.jobassistant.modules.aitools.service.TranslationService;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai-tools/translation")
public class TranslationController {
    private final TranslationService translations;
    public TranslationController(TranslationService translations) { this.translations = translations; }
    @PostMapping
    public ApiResponse<TranslationService.Result> translate(@RequestBody TranslationService.Input input) {
        return ApiResponse.ok(translations.translate(input));
    }
}
