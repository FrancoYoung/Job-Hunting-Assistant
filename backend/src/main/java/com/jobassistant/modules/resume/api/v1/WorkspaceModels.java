package com.jobassistant.modules.resume.api.v1;

import java.time.Instant;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** P2 commands carry concurrency bases, never an owner or a client-supplied fact approval. */
public final class WorkspaceModels {
    private WorkspaceModels() { }
    private static void base(String version, String revision) {
        if ((version == null) != (revision == null)) throw new IllegalArgumentException("Incomplete revision base");
        if (version != null) { id(version, "versionId"); id(revision, "revision"); }
    }
    public record CreateRequest(String operationId, String title) {
        public CreateRequest { id(operationId, "operationId"); text(title, "title", 160); }
    }
    public record RenameRequest(String operationId, String title) {
        public RenameRequest { id(operationId, "operationId"); text(title, "title", 160); }
    }
    public record SaveRequest(String operationId, String expectedVersionId, String expectedRevision, ResumeDocument document) {
        public SaveRequest { id(operationId, "operationId"); base(expectedVersionId, expectedRevision); required(document, "document"); }
    }
    public record CopyRequest(String operationId, String title, String sourceVersionId, String sourceRevision) {
        public CopyRequest { id(operationId, "operationId"); text(title, "title", 160); base(sourceVersionId, sourceRevision); }
    }
    public record RestoreRequest(String operationId, String sourceVersionId, String sourceRevision,
            String expectedVersionId, String expectedRevision) {
        public RestoreRequest { id(operationId, "operationId"); id(sourceVersionId, "sourceVersionId");
            id(sourceRevision, "sourceRevision"); base(expectedVersionId, expectedRevision); }
    }
    public record DeleteRequest(String operationId, String expectedVersionId, String expectedRevision) {
        public DeleteRequest { id(operationId, "operationId"); base(expectedVersionId, expectedRevision); }
    }
    public enum TaskKind { GENERATION, CANDIDATE, EXPORT, SCORE }
    /** Internal orchestration command; no browser endpoint creates or publishes trusted candidates. */
    public record StartTaskRequest(String operationId, TaskKind kind, String expectedVersionId, String expectedRevision) {
        public StartTaskRequest { id(operationId, "operationId"); required(kind, "kind"); base(expectedVersionId, expectedRevision); }
    }
    public record MutationReceipt(String operationId, String kind, String resumeId, String versionId,
            String revision, String taskId, Instant appliedAt) { }
    public record ResumeSummary(String resumeId, String title, String currentVersionId, String currentRevision,
            Instant createdAt, Instant updatedAt) { }
    public record ResumeView(ResumeSummary resume, SavedResumeRevision content) { }
    public record VersionSummary(String versionId, String origin, String sourceVersionId, String headRevision, Instant createdAt) { }
    public record TaskView(String taskId, String resumeId, TaskKind kind, String baseVersionId,
            String baseRevision, String state, Instant createdAt, Instant updatedAt) { }
}
