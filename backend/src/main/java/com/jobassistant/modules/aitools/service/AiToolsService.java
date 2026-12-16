package com.jobassistant.modules.aitools.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.aitools.api.AiToolsApi;
import com.jobassistant.modules.aitools.api.ChangeProposal;

/** Account-scoped public access. Local manual proposals are deliberately excluded. */
@Service
public class AiToolsService implements AiToolsApi {
    private final ChatService chat;
    private final FactCheckService checker;
    public AiToolsService(ChatService chat, FactCheckService checker) { this.chat = chat; this.checker = checker; }
    @Override
    public ChangeProposal getProposal(String taskId) {
        return chat.accountProposal(taskId);
    }
    @Override public ChangeProposal getAutonomousProposal(String taskId) {
        return chat.accountProposal(taskId, true);
    }
    @Override public java.util.List<com.jobassistant.modules.aitools.api.CopilotModels.Check> validateFacts(
            com.jobassistant.modules.profile.api.ProfileSnapshot facts,
            java.util.List<com.jobassistant.modules.resume.api.ResumeSnapshot.Section> sections) {
        return checker.check(facts, sections);
    }
}
