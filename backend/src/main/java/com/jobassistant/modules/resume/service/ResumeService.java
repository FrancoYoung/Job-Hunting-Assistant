package com.jobassistant.modules.resume.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner D: 正式简历内容的读取与保存. Business implementation pending. */
@Service
public class ResumeService implements ResumeApi {
    @Override
    public ResumeSnapshot getSnapshot(String resumeId, String versionId) {
        throw new ModuleNotReadyException("resume");
    }
}
