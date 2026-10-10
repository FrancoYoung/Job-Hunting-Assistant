package com.jobassistant.modules.resume.api;

/** Public cross-module contract. Owner D. */
public record ResumeSnapshot(String resumeId, String versionId, String revision, String language, String targetId, String targetRevision, String profileRevision, java.util.List<Section> sections) {
    public record Section(String sectionId, String title, String content, java.util.List<String> factIds) {}
}
