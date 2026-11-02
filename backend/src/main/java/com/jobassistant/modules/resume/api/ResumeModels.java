package com.jobassistant.modules.resume.api;

import java.time.Instant;
import java.util.List;

public final class ResumeModels {
    private ResumeModels() { }
    public record Design(String templateId, int templateVersion, String color, int fontSize,
                         double lineHeight, int margin) { }
    public record Contact(String name, String phone, String email, String city) { }
    public record Version(String id, String label, Instant createdAt, ResumeSnapshot snapshot,
                          Contact contact, Design design, String taskId) { }
    public record Summary(String id, String name, String currentVersionId, long revision, Instant updatedAt, String storageMode) { }
    public record View(String id, String name, String currentVersionId, long revision, List<Version> versions, String storageMode) { }
    public record Create(String name, String targetId, List<String> factIds, String language, Design design, String requestId) { }
    public record Save(long baseRevision, String name, ResumeSnapshot snapshot, Contact contact, Design design) { }
    public record Confirm(long baseRevision, String taskId, List<String> selectedSectionIds) { }
    public record Restore(long baseRevision, String versionId, String requestId) { }
    public record Copy(long baseRevision, String requestId) { }
}
