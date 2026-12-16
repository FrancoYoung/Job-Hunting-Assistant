package com.jobassistant.modules.aitools.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.api.ScoreModels.*;
import com.jobassistant.modules.jobs.api.JobTarget;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import java.time.*;
import java.util.*;

/** Version 1 storage payloads. Instances are detached; only a successful CAS publishes changes. */
public final class CopilotState {
    private CopilotState() { }
    public static final Duration LEASE = Duration.ofMinutes(5);
    public static class Session {
        public String id = UUID.randomUUID().toString(), owner, source, accountId;
        public String state = "OPEN", taskId, errorCode, errorMessage;
        public Instant createdAt = Instant.now(), expires, leaseUntil;
        public ResumeSnapshot base;
        public com.jobassistant.modules.resume.api.ResumeModels.Contact contact;
        public ProfileSnapshot facts;
        public Result result;
        public Origin scoreOrigin;
        public com.jobassistant.modules.jobs.api.JobTargetDetails target;
        public Analysis analysis;
        public String assistantIntent = "DISCUSS";
        public List<Question> questions = List.of();
        /** User-granted permission for fact-checked candidates to be adopted automatically. */
        public boolean allowAutonomousChanges = false;
        /** Never infer consent from an old session's stored contact. */
        public boolean shareResumeContact = false;
        public List<com.jobassistant.modules.profile.api.ProfileDocument.Experience> experiences = List.of();
        public List<Turn> turns = new ArrayList<>();
        public Map<String, String> requests = new HashMap<>();
        public Map<String, String> answerReceipts = new HashMap<>();
        @JsonIgnore public long revision;
        @JsonCreator public Session() { }
        @JsonCreator(mode = JsonCreator.Mode.DISABLED)
        public Session(String owner, String source, ResumeSnapshot base, ProfileSnapshot facts, Duration retention) {
            this.owner = owner; this.source = source; this.base = base; this.facts = facts;
            this.expires = createdAt.plus(retention);
        }
    }
    public static class Job {
        public String id = UUID.randomUUID().toString(), owner, conversationId, requestId, hash;
        public JobTarget target;
        public Instant createdAt = Instant.now(), expiresAt, leaseUntil;
        public Map<String, Transfer> transfers = new HashMap<>();
        public String state = "RUNNING";
        public Report report;
        @JsonIgnore public long revision;
        @JsonCreator public Job() { }
        @JsonCreator(mode = JsonCreator.Mode.DISABLED)
        public Job(String owner, String conversationId, String requestId, String hash, JobTarget target, Instant expiresAt) {
            this.owner = owner; this.conversationId = conversationId; this.requestId = requestId;
            this.hash = hash; this.target = target; this.expiresAt = expiresAt;
            leaseUntil = Instant.now().plus(LEASE);
        }
    }
    public record Transfer(String suggestionId, String conversationId) { }
}
