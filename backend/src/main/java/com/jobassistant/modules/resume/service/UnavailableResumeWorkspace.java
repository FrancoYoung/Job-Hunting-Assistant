package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.v1.CandidateEnvelope;
import com.jobassistant.modules.resume.api.v1.ResumeWorkspaceApi;
import com.jobassistant.modules.resume.api.v1.SavedResumeRevision;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Local mode never pretends an in-memory document is a persisted resume. */
@Service
@Profile("!mysql")
public class UnavailableResumeWorkspace implements ResumeWorkspaceApi {
    private static ModuleNotReadyException unavailable() { return new ModuleNotReadyException("resume"); }
    @Override public List<ResumeSummary> list() { throw unavailable(); }
    @Override public ResumeView get(String resumeId) { throw unavailable(); }
    @Override public List<VersionSummary> versions(String resumeId) { throw unavailable(); }
    @Override public SavedResumeRevision revision(String resumeId, String versionId, String revision) { throw unavailable(); }
    @Override public MutationReceipt create(CreateRequest request) { throw unavailable(); }
    @Override public MutationReceipt rename(String resumeId, RenameRequest request) { throw unavailable(); }
    @Override public MutationReceipt save(String resumeId, SaveRequest request) { throw unavailable(); }
    @Override public MutationReceipt copy(String resumeId, CopyRequest request) { throw unavailable(); }
    @Override public MutationReceipt restore(String resumeId, RestoreRequest request) { throw unavailable(); }
    @Override public MutationReceipt delete(String resumeId, DeleteRequest request) { throw unavailable(); }
    @Override public MutationReceipt startTask(String resumeId, StartTaskRequest request) { throw unavailable(); }
    @Override public TaskView task(String resumeId, String taskId) { throw unavailable(); }
    @Override public MutationReceipt confirm(String resumeId, CandidateEnvelope.ConfirmRequest request) { throw unavailable(); }
    @Override public TaskView abandon(String resumeId, CandidateEnvelope.ConfirmRequest request) { throw unavailable(); }
}
