package com.jobassistant.modules.jobs.domain;

import java.time.Instant;
import java.util.List;

public final class CampusCollectionModels {
    private CampusCollectionModels() {}
    public record Result(String source, String status, int scanned, int received, int created, int updated,
                         int preserved, int skipped, boolean bounded, String errorCode) {}
    public record Batch(String status, Instant startedAt, Instant finishedAt, List<Result> results) {}
    public record Marker(long resourceRevision, String datasetId) {}
}
