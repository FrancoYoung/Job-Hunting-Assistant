package com.jobassistant.modules.aitools.api;

import com.jobassistant.modules.jobs.api.JobTarget;
import java.time.Instant;
import java.util.List;

/** E owns resume-quality scoring; target coverage is evidence-based, not hiring probability. */
public final class ScoreModels {
    private ScoreModels() { }
    public record Request(String requestId, JobTarget localTarget, Boolean externalProcessingConsent,
                          String expectedVersionId, String expectedRevision) {
        public Request(String requestId, JobTarget localTarget, Boolean externalProcessingConsent) {
            this(requestId, localTarget, externalProcessingConsent, null, null);
        }
    }
    public record SectionTitle(String sectionId, String title) { }
    public record Panel(String versionId, String revision, String profileRevision, String targetTitle, String company,
                        List<SectionTitle> sections, List<Report> reports) { }
    public record Handoff(String requestId) { }
    public record Quote(String sectionId, String quote, List<String> factIds) { }
    public record Dimension(String code, String label, int weight, int score, Integer level, String reason, List<Quote> evidence) { }
    public record Requirement(String id, String text, String status, String reason, List<Quote> evidence) { }
    public record Suggestion(String id, String dimension, String sectionId, String issue, String action, String kind, List<String> factIds) { }
    public record Report(String id, String conversationId, String requestId, Instant createdAt, Instant expiresAt,
                         String source, String resumeId, String baseVersionId, String baseRevision, String profileRevision,
                         JobTarget target, String targetStatus, String contextHash, String rubricVersion, String model,
                         int overall, List<Dimension> dimensions, List<Requirement> requirements, List<Suggestion> suggestions) { }
    public record Origin(String scoreId, String suggestionId, String sectionId, String dimension, JobTarget target) { }
}
