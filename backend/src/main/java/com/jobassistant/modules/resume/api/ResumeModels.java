package com.jobassistant.modules.resume.api;

import java.time.Instant;
import java.util.List;

public final class ResumeModels {
    private ResumeModels() { }
    public record Photo(String dataUrl, int widthMm, int heightMm) { }
    public record Design(String templateId, int templateVersion, String color, int fontSize,
                         double lineHeight, int margin,
                         @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) Photo photo) {
        public Design(String templateId, int templateVersion, String color, int fontSize, double lineHeight, int margin) {
            this(templateId, templateVersion, color, fontSize, lineHeight, margin, null);
        }
    }
    public record Contact(String name, String phone, String email, String city) { }
    public record Version(String id, String label, Instant createdAt, ResumeSnapshot snapshot,
                          Contact contact, Design design, String taskId) { }
    public record Summary(String id, String name, String currentVersionId, long revision, Instant updatedAt, String storageMode) { }
    public record View(String id, String name, String currentVersionId, long revision, List<Version> versions, String storageMode) { }
    public record Create(String name, String targetId, List<String> factIds, String language, Design design, String requestId,
                         @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) Contact contact,
                         @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String expectedProfileRevision,
                         @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String expectedTargetRevision) {
        public Create(String name, String targetId, List<String> factIds, String language, Design design, String requestId, Contact contact) {
            this(name, targetId, factIds, language, design, requestId, contact, null, null);
        }
        public Create(String name, String targetId, List<String> factIds, String language, Design design, String requestId) {
            this(name, targetId, factIds, language, design, requestId, null);
        }
    }
    public record Save(long baseRevision, String name, ResumeSnapshot snapshot, Contact contact, Design design) { }
    public record Confirm(long baseRevision, String taskId, List<String> selectedSectionIds) { }
    public record Restore(long baseRevision, String versionId, String requestId) { }
    public record Copy(long baseRevision, String requestId) { }
}
