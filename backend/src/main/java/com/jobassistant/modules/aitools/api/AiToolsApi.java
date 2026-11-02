package com.jobassistant.modules.aitools.api;

/** Owner E. Consumers depend on this interface, never internal services. */
public interface AiToolsApi {
    ChangeProposal getProposal(String taskId);
    java.util.List<CopilotModels.Check> validateFacts(com.jobassistant.modules.profile.api.ProfileSnapshot facts,
            java.util.List<com.jobassistant.modules.resume.api.ResumeSnapshot.Section> sections);
}
