package com.jobassistant.modules.aitools.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.aitools.api.AiToolsApi;
import com.jobassistant.modules.aitools.api.ChangeProposal;

/** Account-scoped public access. Local manual proposals are deliberately excluded. */
@Service
public class AiToolsService implements AiToolsApi {
    private final ChatService chat;
    public AiToolsService(ChatService chat) { this.chat = chat; }
    @Override
    public ChangeProposal getProposal(String taskId) {
        return chat.accountProposal(taskId);
    }
}
