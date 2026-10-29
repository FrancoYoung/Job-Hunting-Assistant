package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.GenerationModels.*;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.service.generation.GenerationPipeline;
import com.jobassistant.modules.resume.web.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Decode contract tests; trusted ownership and publication are exercised on real MySQL separately. */
class GenerationControllerTest {
    ResumeGenerationService service;
    MockMvc mvc;
    @BeforeEach void setup(){
        service=mock(ResumeGenerationService.class);
        @SuppressWarnings("unchecked") ObjectProvider<ResumeGenerationService> provider=mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(service);
        mvc=MockMvcBuilders.standaloneSetup(new GenerationController(provider)).setControllerAdvice(new ResumeWorkspaceExceptionHandler()).build();
    }
    @Test void forwardsOnlyOperationAndTargetAndExposesSeparateStatuses()throws Exception{
        when(service.request("resume-1",new Request("op-1","target-1"))).thenReturn(new View("task-1","resume-1","target-1","QUEUED","NOT_SAVED","NOT_REQUESTED",null,null,null,null,Instant.EPOCH,Instant.EPOCH));
        mvc.perform(post("/api/resume/v1/resumes/resume-1/generations").contentType(MediaType.APPLICATION_JSON).content("{\"operationId\":\"op-1\",\"targetId\":\"target-1\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.taskId").value("task-1"))
            .andExpect(jsonPath("$.data.contentStatus").value("NOT_SAVED")).andExpect(jsonPath("$.data.pdfStatus").value("NOT_REQUESTED"));
        verify(service).request("resume-1",new Request("op-1","target-1"));
    }
    @Test void rejectsClientOwnerFactsValidationAndMalformedFields()throws Exception{
        for(String body:List.of("","null","{}","[]","{",
            "{\"operationId\":\"op-1\"}","{\"targetId\":\"target-1\"}",
            "{\"operationId\":null,\"targetId\":\"target-1\"}",
            "{\"operationId\":\"op-1\",\"targetId\":\"target-1\"}{}","{\"operationId\":\"op-1\",\"targetId\":null}",
            "{\"operationId\":\"op-1\",\"targetId\":7}","{\"operationId\":\"op-1\",\"targetId\":\"x\",\"targetId\":\"y\"}",
            "{\"operationId\":\"op-1\",\"targetId\":\"x\",\"ownerUserId\":\"victim\"}",
            "{\"operationId\":\"op-1\",\"targetId\":\"x\",\"facts\":[]}",
            "{\"operationId\":\"op-1\",\"targetId\":\"x\",\"validated\":true}"))
            mvc.perform(post("/api/resume/v1/resumes/resume-1/generations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"));
        verifyNoInteractions(service);
    }
    @Test void capabilitiesAndTaskLookupUseAuthorizedService()throws Exception{
        when(service.capabilities()).thenReturn(new GenerationPipeline.Capabilities(false,true,false,false,List.of("事实校验尚未就绪")));
        mvc.perform(get("/api/resume/v1/generation-capabilities")).andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(false));
        mvc.perform(get("/api/resume/v1/resumes/resume-1/generations/task-1")).andExpect(status().isOk());
        verify(service).get("resume-1","task-1");
    }
    @Test void failureReturnsSafeTypedErrorAndLargeBodiesAreRejected()throws Exception{
        when(service.request(anyString(),any(Request.class))).thenThrow(new ResumeException(503,"GENERATION_DEPENDENCY_NOT_READY","生成依赖尚未就绪"));
        mvc.perform(post("/api/resume/v1/resumes/resume-1/generations").contentType(MediaType.APPLICATION_JSON).content("{\"operationId\":\"op-1\",\"targetId\":\"target-1\"}"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("GENERATION_DEPENDENCY_NOT_READY"));
        mvc.perform(post("/api/resume/v1/resumes/resume-1/generations").contentType(MediaType.APPLICATION_JSON).content(" ".repeat(512*1024+1)))
            .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("REQUEST_TOO_LARGE"));
    }
}
