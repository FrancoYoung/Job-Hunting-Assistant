package com.jobassistant.modules.profile.api;

import java.util.List;

public record PdfImportResult(PdfOriginal original, String text, ImportPreview preview, boolean partial, List<String> warnings) {
    public PdfImportResult { warnings = List.copyOf(warnings); }
}
