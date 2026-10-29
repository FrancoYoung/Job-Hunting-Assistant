package com.jobassistant.modules.resume.api.v1;

import com.jobassistant.modules.resume.api.v1.WorkspaceModels.TaskView;

/** Trusted in-process worker boundary. Never expose this as an HTTP request deserializer. */
public interface ResumeTaskPublisher {
    void publishCandidate(CandidateEnvelope candidate);
    /** Current-state check only, not a lease: final publication must recheck inside its own guarded write transaction. */
    TaskView requireActiveTask(String taskId);
}
