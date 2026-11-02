package com.jobassistant.modules.jobs.api;

import java.time.Instant;

/** C-owned immutable company/JD context. The target ID is always owner-checked by C. */
public record JobTargetDetails(JobTarget target, String company, String responsibilities, String rawJd,
                               String sourceUrl, Instant retrievedAt) { }
