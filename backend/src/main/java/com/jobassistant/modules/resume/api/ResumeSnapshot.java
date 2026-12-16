package com.jobassistant.modules.resume.api;

/** Public cross-module contract. Owner D. */
public record ResumeSnapshot(String resumeId, String versionId, String revision, String language, String targetId, String targetRevision, String profileRevision, java.util.List<Section> sections) {
    public ResumeSnapshot { sections = sections == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(sections)); }
    /** Apply the same content constraints used when creating a formal version. */
    public static void validateSections(java.util.List<Section> sections) {
        com.jobassistant.modules.resume.service.ResumeRules.sections(sections);
    }
    public record Section(String sectionId, String title, String content, java.util.List<String> factIds,
                          String kind, String organization, String startDate, String endDate) {
        public Section {
            factIds = factIds == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(factIds));
            kind = kind == null ? "CUSTOM" : kind;
            organization = organization == null ? "" : organization;
            startDate = startDate == null ? "" : startDate;
            endDate = endDate == null ? "" : endDate;
        }
        public Section(String sectionId, String title, String content, java.util.List<String> factIds) {
            this(sectionId, title, content, factIds, "CUSTOM", "", "", "");
        }
    }
}
