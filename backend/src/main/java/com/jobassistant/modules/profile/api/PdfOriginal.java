package com.jobassistant.modules.profile.api;

import java.time.Instant;

/** Original bytes are private and never embedded in the ordinary profile DTO. */
public record PdfOriginal(String importId, String fileName, long size, int pageCount, Instant createdAt) {}
