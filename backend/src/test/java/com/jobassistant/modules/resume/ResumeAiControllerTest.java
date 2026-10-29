package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.AiCollaborationModels.*;
import com.jobassistant.modules.resume.service.ai.ResumeAiCollaborationService;
import com.jobassistant.modules.resume.web.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ResumeAiControllerTest {
    ResumeAiCollaborationService service;MockMvc mvc;
    @SuppressWarnings("unchecked") @BeforeEach void setup(){service=mock(ResumeAiCollaborationService.class);ObjectProvider<ResumeAiCollaborationService> provider=mock(ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(service);mvc=MockMvcBuilders.standaloneSetup(new ResumeAiController(provider)).setControllerAdvice(new ResumeWorkspaceExceptionHandler()).build();}
    @Test void selectorsAndMessagesArePassedWithoutTrustedBrowserFields()throws Exception{
        mvc.perform(post("/api/resume/v1/resumes/resume-1/candidates").contentType(MediaType.APPLICATION_JSON).content("{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":\"精简描述\"}"))
            .andExpect(status().isOk());verify(service).requestCandidate("resume-1",new CandidateRequest("op-1","v1","r1","精简描述"));
        mvc.perform(post("/api/resume/v1/resumes/resume-1/scores").contentType(MediaType.APPLICATION_JSON).content("{\"operationId\":\"op-2\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\"}"))
            .andExpect(status().isOk());verify(service).requestScore("resume-1",new ScoreRequest("op-2","v1","r1"));
    }
    @Test void unknownMissingNullDuplicateOrCoercedDataCannotProvideEvidence()throws Exception{
        for(String body:java.util.List.of("{}","null","[]","{", "{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":null}",
            "{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":12}",
            "{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":\"x\",\"validated\":true}",
            "{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":\"x\",\"ownerUserId\":\"victim\"}",
            "{\"operationId\":\"op-1\",\"expectedVersionId\":\"v1\",\"expectedRevision\":\"r1\",\"message\":\"x\",\"message\":\"y\"}"))
            mvc.perform(post("/api/resume/v1/resumes/resume-1/candidates").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"));
        verifyNoInteractions(service);
    }
    @Test void viewsAndNotificationRetryOnlyUseAuthorizedServerSideTaskIds()throws Exception{
        mvc.perform(get("/api/resume/v1/ai-capabilities")).andExpect(status().isOk());
        mvc.perform(get("/api/resume/v1/resumes/resume-1/candidates/task-1")).andExpect(status().isOk());
        mvc.perform(get("/api/resume/v1/resumes/resume-1/scores/task-2")).andExpect(status().isOk());
        mvc.perform(get("/api/resume/v1/resumes/resume-1/candidates/task-1/notification")).andExpect(status().isOk());
        mvc.perform(post("/api/resume/v1/resumes/resume-1/candidates/task-1/notification/retry")).andExpect(status().isOk());
        verify(service).retryNotification("resume-1","task-1");verify(service).notification("resume-1","task-1");verify(service).score("resume-1","task-2");verify(service).candidate("resume-1","task-1");
    }
    @Test void pendingOrFailedRepliesCannotSmuggleUnvalidatedPayloads(){
        var document=ResumePersistenceTest.confirmed();var basis=ResumePersistenceTest.basis();var time=java.time.Instant.EPOCH;
        var saved=new com.jobassistant.modules.resume.api.v1.SavedResumeRevision("owner-1","resume-1","version-1","revision-1",document,basis);
        var report=new ScoreReport("score-1",Binding.of(saved),80,java.util.List.of(new Dimension("结构",80,"测试理由")),java.util.List.of(),"rubric-v1",time,time.plusSeconds(60));
        var validation=new com.jobassistant.modules.resume.api.v1.CandidateEnvelope.ValidationEvidence(com.jobassistant.modules.resume.api.v1.CandidateEnvelope.ValidationResult.PASSED,
            com.jobassistant.modules.resume.api.v1.ContractDigests.sha256(document),com.jobassistant.modules.resume.api.v1.ContractDigests.sha256(basis.profile()),com.jobassistant.modules.resume.api.v1.ContractDigests.sha256(basis.target()),"validator-v1",time);
        var envelope=new com.jobassistant.modules.resume.api.v1.CandidateEnvelope("task-1","owner-1","resume-1","version-1","revision-1",document,basis,validation.contentSha256(),validation,
            com.jobassistant.modules.resume.api.v1.CandidateEnvelope.Status.READY,java.util.List.of(),time.plusSeconds(60));
        for(String state:java.util.List.of("PENDING","FAILED")){
            org.assertj.core.api.Assertions.assertThatThrownBy(()->new ScoreReply(state,report,null)).isInstanceOf(IllegalArgumentException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(()->new CandidateReply(state,envelope,java.util.List.of(),null)).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void bodyIsBoundBeforeDecoding()throws Exception{mvc.perform(post("/api/resume/v1/resumes/resume-1/candidates").contentType(MediaType.APPLICATION_JSON).content(" ".repeat(512*1024+1))).andExpect(status().isPayloadTooLarge());verifyNoInteractions(service);}
}
