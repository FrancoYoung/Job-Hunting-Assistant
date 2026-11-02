package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.web.*;
import com.jobassistant.shared.error.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ResumeHttpContractTest {
    @Test void publicProviderFailuresRemainActionableAtResumeBoundary() throws Exception {
        var resumes = mock(ResumeService.class); var versions = mock(ResumeVersionService.class);
        when(versions.confirm(eq("r"), any())).thenThrow(new ModuleApiException(503, "AI_NOT_CONFIGURED", "请配置服务端模型。"));
        var mvc = MockMvcBuilders.standaloneSetup(new ResumeController(resumes, versions, mock(PdfExportService.class)))
                .setControllerAdvice(new ResumeExceptionHandler(), new GlobalExceptionHandler()).addFilters(new ResumeCacheFilter()).build();
        mvc.perform(post("/api/resume/r/confirm").contentType("application/json").content("{\"baseRevision\":1,\"taskId\":\"task\",\"selectedSectionIds\":[\"s1\"]}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_CONFIGURED"))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(put("/api/resume/r").contentType("application/json").content("{broken"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("RESUME_INVALID"));
    }
}
