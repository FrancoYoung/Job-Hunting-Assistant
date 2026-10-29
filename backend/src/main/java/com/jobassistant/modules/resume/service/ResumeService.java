package com.jobassistant.modules.resume.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner D: non-MySQL mode stays explicitly unavailable; MysqlResumeService owns persistent business. */
@Service
@org.springframework.context.annotation.Profile("!mysql")
public class ResumeService implements ResumeApi {
    @Override
    public ResumeSnapshot getSnapshot(String resumeId, String versionId) {
        throw new ModuleNotReadyException("resume");
    }
}
