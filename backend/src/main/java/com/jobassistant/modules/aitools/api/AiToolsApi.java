package com.jobassistant.modules.aitools.api;

/** Owner E. Consumers depend on this interface, never internal services. */
public interface AiToolsApi {
    ChangeProposal getProposal(String taskId);
}
