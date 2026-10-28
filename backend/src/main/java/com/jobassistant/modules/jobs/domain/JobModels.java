package com.jobassistant.modules.jobs.domain;

import java.time.Instant;
import java.util.List;

/** C-internal persistence and HTTP models. Public JobTarget remains backwards compatible. */
public final class JobModels {
    private JobModels() {}
    public enum Kind { CATEGORY, PROFILE, RECRUITMENT, JD, SNAPSHOT, MATCH, COLLECTION, IMPORT, PUBLIC_COLLECTION }
    public record Entry(String id, String owner, long revision, String payload, Instant updatedAt) {}
    public record Resource<T>(String id, long revision, Instant updatedAt, T value) {}
    public record Category(String name, String parentId) {}
    public record Conditions(String city, String education, String grade) {}
    public record SourceEvidence(String provider, Instant retrievedAt, String publishedDate, String employmentType,
                                 List<String> cities, Instant reviewAfter, String contentHash) {}
    public record Posting(String title, String categoryId, String directionId, String company,
                          String responsibilities, String rawJd, List<Requirement> requirements,
                          Conditions conditions, String status, String source, String sourceUrl,
                          String sourceKey, Instant validUntil, SourceEvidence sourceEvidence) {
        public Posting(String title, String categoryId, String directionId, String company, String responsibilities,
                       String rawJd, List<Requirement> requirements, Conditions conditions, String status, String source,
                       String sourceUrl, String sourceKey, Instant validUntil) {
            this(title, categoryId, directionId, company, responsibilities, rawJd, requirements, conditions, status,
                    source, sourceUrl, sourceKey, validUntil, null);
        }
    }
    public record JdDraft(String rawText, String status, String parser, Posting candidate, String errorCode) {}
    public record Snapshot(String sourceType, String sourceId, long sourceRevision, Posting target) {}
    public record Assessment(String snapshotId, TargetRequirements target, EvidenceBatch evidence,
                             com.jobassistant.modules.profile.api.ProfileSnapshot profile, MatchResult result) {}
    public record CollectionRun(String source, String status, int received, int created, int skipped,
                                String errorCode, Instant startedAt, Instant finishedAt) {}
    public record Page<T>(List<T> items, long total, int page, int size) {}
    public record ConditionCheck(String field, String expected, String actual, String status) {}
}
