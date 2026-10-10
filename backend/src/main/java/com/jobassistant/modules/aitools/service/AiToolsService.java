package com.jobassistant.modules.aitools.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.aitools.api.AiToolsApi;
import com.jobassistant.modules.aitools.api.ChangeProposal;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner E: 修改候选的公开查询接口. Business implementation pending. */
@Service
public class AiToolsService implements AiToolsApi {
    @Override
    public ChangeProposal getProposal(String taskId) {
        throw new ModuleNotReadyException("ai-tools");
    }
}
