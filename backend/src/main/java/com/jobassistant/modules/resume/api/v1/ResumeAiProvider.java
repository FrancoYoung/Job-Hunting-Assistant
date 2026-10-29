package com.jobassistant.modules.resume.api.v1;

import com.jobassistant.modules.resume.api.v1.AiCollaborationModels.*;

/**
 * Proposed complete-v1 E adapter SPI. No production implementation is installed until E publishes
 * compatible public APIs. Legacy flat ChangeProposal is not sufficient and is never promoted.
 * Calls run without a browser ThreadLocal principal; context owner is server-authorized by D.
 * Candidate validation must cover every visible field using only context.saved.basis.profile as facts,
 * never treating the edited source document or the job requirements as confirmed personal evidence.
 * Repeated candidate/score calls use the same D taskId and must start/poll one idempotent E task.
 * Saved notifications are at-least-once; the recipient must deduplicate the stable eventId.
 */
public interface ResumeAiProvider {
    boolean candidatesReady();
    boolean scoresReady();
    boolean notificationsReady();
    CandidateReply candidate(String taskId,Context context,String instruction);
    ScoreReply score(String taskId,Context context);
    void saved(String eventId,String ownerUserId,CandidateEnvelope.SaveReceipt receipt);
}
