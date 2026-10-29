package com.jobassistant.modules.resume.api.v1;

import java.time.Instant;
import java.util.List;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** D-owned complete-v1 contracts. Browser commands contain selectors, never trusted evidence. */
public final class AiCollaborationModels {
    private AiCollaborationModels() { }
    public record CandidateRequest(String operationId,String expectedVersionId,String expectedRevision,String message){
        public CandidateRequest{id(operationId,"operationId");id(expectedVersionId,"expectedVersionId");id(expectedRevision,"expectedRevision");text(message,"message",4000);}
    }
    public record ScoreRequest(String operationId,String expectedVersionId,String expectedRevision){
        public ScoreRequest{id(operationId,"operationId");id(expectedVersionId,"expectedVersionId");id(expectedRevision,"expectedRevision");}
    }
    public record Capabilities(boolean candidatesReady,boolean scoresReady,boolean notificationsReady,boolean legacyComponentsReady,List<String> blockers){ }
    public record Binding(String ownerUserId,String resumeId,String versionId,String revision,String contentSha256,
            String profileRevision,String profileSha256,String targetId,String targetRevision,String targetSha256){
        public Binding{id(ownerUserId,"ownerUserId");id(resumeId,"resumeId");id(versionId,"versionId");id(revision,"revision");hash(contentSha256,"contentSha256");
            id(profileRevision,"profileRevision");hash(profileSha256,"profileSha256");id(targetId,"targetId");id(targetRevision,"targetRevision");hash(targetSha256,"targetSha256");}
        public static Binding of(SavedResumeRevision saved){
            required(saved.basis(),"basis");return new Binding(saved.ownerUserId(),saved.resumeId(),saved.versionId(),saved.revision(),ContractDigests.sha256(saved.document()),
                saved.basis().profile().revision(),ContractDigests.sha256(saved.basis().profile()),saved.basis().target().targetId(),saved.basis().target().revision(),ContractDigests.sha256(saved.basis().target()));
        }
    }
    public record Context(SavedResumeRevision saved,Binding binding){
        public Context{required(saved,"saved");required(binding,"binding");if(!binding.equals(Binding.of(saved)))throw new IllegalArgumentException("Mismatched context binding");}
    }
    public record CandidateReply(String state,CandidateEnvelope candidate,List<String> changes,String errorCode){
        public CandidateReply{if(!List.of("PENDING","READY","BLOCKED","FAILED").contains(state))throw new IllegalArgumentException("Invalid candidate state");changes=list(changes,"changes",0,100);changes.forEach(x->text(x,"change",1000));
            if(List.of("READY","BLOCKED").contains(state)!=(candidate!=null))throw new IllegalArgumentException("Candidate state and payload disagree");}
    }
    public record CandidateView(String taskId,String resumeId,String state,String baseVersionId,String baseRevision,boolean current,
            ResumeDocument candidateDocument,String contentSha256,List<String> changes,List<String> conflicts,Instant expiresAt,String errorCode){ }
    public record Dimension(String label,int score,String reason){public Dimension{text(label,"label",100);text(reason,"reason",2000);if(score<0||score>100)throw new IllegalArgumentException("Score out of range");}}
    public record ScoreReport(String scoreId,Binding binding,int overall,List<Dimension> dimensions,List<String> suggestions,String rubricVersion,Instant createdAt,Instant expiresAt){
        public ScoreReport{id(scoreId,"scoreId");required(binding,"binding");if(overall<0||overall>100)throw new IllegalArgumentException("Score out of range");dimensions=list(dimensions,"dimensions",1,20);
            suggestions=list(suggestions,"suggestions",0,100);suggestions.forEach(x->text(x,"suggestion",2000));id(rubricVersion,"rubricVersion");required(createdAt,"createdAt");required(expiresAt,"expiresAt");
            if(!expiresAt.isAfter(createdAt))throw new IllegalArgumentException("Invalid score validity");}
    }
    public record ScoreReply(String state,ScoreReport report,String errorCode){
        public ScoreReply{if(!List.of("PENDING","READY","FAILED").contains(state))throw new IllegalArgumentException("Invalid score state");if("READY".equals(state)!=(report!=null))throw new IllegalArgumentException("Score state and report disagree");}
    }
    public record ScoreView(String taskId,String resumeId,String state,boolean current,ScoreReport report,String errorCode){ }
    public record NotificationView(String eventId,String taskId,String state,int attempts,String errorCode){ }
}
