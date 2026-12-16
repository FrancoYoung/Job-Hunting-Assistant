package com.jobassistant.modules.aitools.api;

import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import java.time.Instant;
import java.util.List;

/** E-owned local integration contracts. Formal resume writes always belong to D. */
public final class CopilotModels {
    private CopilotModels() { }
    public record Start(String resumeId, String versionId, ResumeSnapshot localResume,
                        ProfileSnapshot localFacts, Boolean localConfirmed, Boolean externalProcessingConsent,
                        Boolean allowAutonomousChanges, String targetId, Boolean shareResumeContact, String expectedResumeRevision) {
        public Start(String resumeId, String versionId, ResumeSnapshot localResume, ProfileSnapshot localFacts,
                     Boolean localConfirmed, Boolean externalProcessingConsent, Boolean allowAutonomousChanges, String targetId) {
            this(resumeId, versionId, localResume, localFacts, localConfirmed, externalProcessingConsent, allowAutonomousChanges, targetId, false, null);
        }
        public Start(String resumeId, String versionId, ResumeSnapshot localResume, ProfileSnapshot localFacts, Boolean localConfirmed, Boolean externalProcessingConsent) {
            this(resumeId, versionId, localResume, localFacts, localConfirmed, externalProcessingConsent, false, null);
        }
        public Start(String resumeId, String versionId, ResumeSnapshot localResume, ProfileSnapshot localFacts,
                     Boolean localConfirmed, Boolean externalProcessingConsent, String targetId) {
            this(resumeId, versionId, localResume, localFacts, localConfirmed, externalProcessingConsent, false, targetId);
        }
    }
    public record Message(String requestId, String content) { }
    public record Answer(String id, String question, String answer, String factId) { }
    public record AnswerSyncRequest(List<Answer> answers, boolean allowProfileSync, String requestId) {
        public AnswerSyncRequest(List<Answer> answers, boolean allowProfileSync) {
            this(answers, allowProfileSync, null);
        }
    }
    public record Turn(String role, String content) { }
    public record Question(String id, String prompt, List<String> options, String kind) {
        public Question {
            // Older persisted questions carry no classification and may concern tone or job preferences.
            kind = "FACT".equals(kind) ? "FACT" : "PREFERENCE";
        }
        public Question(String id, String prompt, List<String> options) {
            this(id, prompt, options, "PREFERENCE");
        }
    }
    public record ConversationSummary(String id, String state, String source, Instant createdAt, Instant expiresAt, String title,
                                      String resumeId, String versionId) { }
    public record Evidence(String factId, String quote) { }
    public record Check(String sectionId, String status, List<String> factIds, String reason, List<Evidence> evidence) { }
    public record Result(String status, String source, List<String> requirements,
                         List<Check> checks, ChangeProposal proposal) { }
    public record Gap(String requirement, String status, List<String> factIds, String reason, String question) { }
    public record Analysis(List<Gap> gaps, String profileRevision) { }
    public record AutoAdoption(String state, String message) { }
    public record Conversation(String id, String state, String source, Instant expiresAt,
                               ResumeSnapshot base, List<Turn> messages, String taskId,
                               Result result, String errorCode, String errorMessage, ScoreModels.Origin scoreOrigin,
                               com.jobassistant.modules.jobs.api.JobTargetDetails target, Analysis analysis,
                               com.jobassistant.modules.resume.api.ResumeApi.ProposalAdoption adoption,
                               String assistantIntent, List<Question> questions, boolean allowAutonomousChanges,
                               AutoAdoption autoAdoption, boolean shareResumeContact) { }
}
