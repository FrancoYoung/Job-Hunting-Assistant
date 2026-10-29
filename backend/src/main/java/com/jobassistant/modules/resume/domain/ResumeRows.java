package com.jobassistant.modules.resume.domain;

import java.time.Instant;

/** D-owned persistence values. Authorization and command validation belong to the service. */
public final class ResumeRows {
    private ResumeRows() { }

    public record DocumentRow(String id, String owner, String title, String state,
            String currentVersion, String currentRevision, Instant createdAt, Instant updatedAt) { }

    public record VersionRow(String id, String resumeId, String origin, String sourceVersion,
            String headRevision, Instant createdAt) { }

    public record RevisionRow(String id, String versionId, String documentJson, String basisJson,
            String contentHash, Instant createdAt) { }

    public record OperationRow(String owner, String id, String kind, String requestHash,
            String receiptJson, Instant createdAt) { }

    public record TaskRow(String id, String owner, String resumeId, String kind,
            String baseVersion, String baseRevision, String state, String payloadJson,
            Instant createdAt, Instant updatedAt) { }
}
