package com.jobassistant.modules.resume.api.v1;

import java.util.List;
import com.jobassistant.modules.resume.api.v1.ExportModels.*;

public interface ResumeExportApi {
    ExportView request(String resumeId, ExportRequest request);
    ExportView get(String resumeId, String exportId);
    List<ExportView> list(String resumeId, String versionId, String revision);
    PdfDownload file(String resumeId, String exportId, boolean download);
    /** Internal P5 preview reservation: trusted persisted candidate, no formal version write. */
    ExportView candidate(String resumeId, String taskId);
}
