package com.jobassistant.modules.jobs.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.jobs.api.JobTarget;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner C: 目标岗位快照. Business implementation pending. */
@Service
public class JobsService implements JobsApi {
    @Override
    public JobTarget getTarget(String targetId) {
        throw new ModuleNotReadyException("jobs");
    }
}
