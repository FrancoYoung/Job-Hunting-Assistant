package com.jobassistant.modules.profile.service;

import java.util.List;

/** Extraction is separate from candidate parsing and original storage. */
public interface PdfTextExtractor {
    int MAX_BYTES = 10 * 1024 * 1024;
    int MAX_PAGES = 20;
    record Extraction(int pageCount, String text, boolean partial, List<String> warnings) {
        public Extraction { warnings = List.copyOf(warnings); }
    }
    Extraction extract(byte[] content);
}
