package com.jobassistant.modules.jobs.domain;

import java.time.Instant;
import java.util.List;

public final class CampusCollectionModels {
    private CampusCollectionModels() {}
    public record Result(String source, String status, int scanned, int received, int created, int updated,
                         int preserved, int skipped, boolean bounded, String errorCode, Integer failedDetails, Integer failedPages) {
        // Older PUBLIC_COLLECTION JSON has no request counters. Accept missing values without
        // relaxing Jackson's handling of missing primitive fields for other records.
        public Result {
            failedDetails = failedDetails == null ? 0 : failedDetails;
            failedPages = failedPages == null ? 0 : failedPages;
        }
        public Result(String source, String status, int scanned, int received, int created, int updated,
                      int preserved, int skipped, boolean bounded, String errorCode) {
            this(source, status, scanned, received, created, updated, preserved, skipped, bounded, errorCode, 0, 0);
        }
    }
    public record Batch(String status, Instant startedAt, Instant finishedAt, List<Result> results) {}
    public record Marker(long resourceRevision, String datasetId) {}
}
