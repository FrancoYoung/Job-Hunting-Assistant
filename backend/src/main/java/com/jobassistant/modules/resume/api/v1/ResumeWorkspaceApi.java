package com.jobassistant.modules.resume.api.v1;

import java.util.List;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;

/** Every entry resolves the trusted current user; callers cannot nominate another owner. */
public interface ResumeWorkspaceApi {
    List<ResumeSummary> list();
    ResumeView get(String resumeId);
    List<VersionSummary> versions(String resumeId);
    SavedResumeRevision revision(String resumeId, String versionId, String revision);
    MutationReceipt create(CreateRequest request);
    MutationReceipt rename(String resumeId, RenameRequest request);
    MutationReceipt save(String resumeId, SaveRequest request);
    MutationReceipt copy(String resumeId, CopyRequest request);
    MutationReceipt restore(String resumeId, RestoreRequest request);
    MutationReceipt delete(String resumeId, DeleteRequest request);
    MutationReceipt startTask(String resumeId, StartTaskRequest request);
    TaskView task(String resumeId, String taskId);
    MutationReceipt confirm(String resumeId, CandidateEnvelope.ConfirmRequest request);
    TaskView abandon(String resumeId, CandidateEnvelope.ConfirmRequest request);
}
