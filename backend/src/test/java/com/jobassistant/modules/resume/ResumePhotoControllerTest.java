package com.jobassistant.modules.resume;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.web.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class ResumePhotoControllerTest {
    ResumePhotoService service;MockMvc mvc;
    @BeforeEach void setup(){service=mock(ResumePhotoService.class);@SuppressWarnings("unchecked") ObjectProvider<ResumePhotoService> p=mock(ObjectProvider.class);when(p.getIfAvailable()).thenReturn(service);
        mvc=MockMvcBuilders.standaloneSetup(new ResumePhotoController(p)).setControllerAdvice(new ResumeWorkspaceExceptionHandler()).build();}
    @Test void choicesAreExplicitlyUnavailableWithoutProvider()throws Exception{
        when(service.options("resume-1")).thenReturn(new PhotoModels.Options(false,List.of()));
        mvc.perform(get("/api/resume/v1/resumes/resume-1/photo-options")).andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(false)).andExpect(jsonPath("$.data.items").isEmpty());
    }
    @Test void previewRequiresExactHashAndPrivateHeaders()throws Exception{
        String hash="a".repeat(64);byte[] bytes=PhotoBytesTest.pngFixture(17);when(service.preview("resume-1","photo-1",hash)).thenReturn(bytes);
        mvc.perform(get("/api/resume/v1/resumes/resume-1/photo-options/photo-1/file").param("sha256",hash))
            .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(header().string("Cache-Control","private, no-store, max-age=0"))
            .andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(content().bytes(bytes));
        mvc.perform(get("/api/resume/v1/resumes/resume-1/photo-options/photo-1/file")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"));
    }
    @Test void applyOnlyAcceptsSelectorHashAndRevisionNotClientAsset()throws Exception{
        var request=new PhotoModels.Apply("op-1","v1","r1","photo-1","a".repeat(64));String valid=ContractJson.write(request);
        mvc.perform(post("/api/resume/v1/resumes/resume-1/photo").contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isOk());verify(service).apply("resume-1",request);clearInvocations(service);
        for(var body:List.of("{}","null",valid+"{}",valid.replace("\"expectedSha256\":\""+"a".repeat(64)+"\"","\"expectedSha256\":null"),valid.substring(0,valid.length()-1)+",\"ownerUserId\":\"victim\"}",valid.substring(0,valid.length()-1)+",\"bytes\":\"fake\"}"))
            mvc.perform(post("/api/resume/v1/resumes/resume-1/photo").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTENT"));
        verifyNoInteractions(service);
    }
    @Test void giantInputAndProviderErrorsDoNotLeakPrivateBodies()throws Exception{
        mvc.perform(post("/api/resume/v1/resumes/resume-1/photo").contentType(MediaType.APPLICATION_JSON).content(" ".repeat(512*1024+1))).andExpect(status().isPayloadTooLarge());
        when(service.options("resume-1")).thenThrow(new ResumeException(404,"RESOURCE_NOT_FOUND","资源不存在"));
        mvc.perform(get("/api/resume/v1/resumes/resume-1/photo-options")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
}
