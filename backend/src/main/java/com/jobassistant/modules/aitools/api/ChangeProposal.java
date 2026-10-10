package com.jobassistant.modules.aitools.api;

/** Public cross-module contract. Owner E. */
public record ChangeProposal(String taskId, String baseVersionId, String baseRevision, com.jobassistant.modules.resume.api.ResumeSnapshot candidate, java.util.List<String> changes, java.util.List<String> conflicts) {

}
