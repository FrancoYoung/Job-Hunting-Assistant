package com.jobassistant.modules.resume.api.v1;

import java.time.Instant;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** Browser requests carry selectors, never facts, model output or validator approval. */
public final class GenerationModels {
    private GenerationModels() { }
    public record Request(String operationId, String targetId) {
        public Request { operationId=id(operationId,"operationId");targetId=id(targetId,"targetId"); }
    }
    public record View(String taskId,String resumeId,String targetId,String status,String contentStatus,
            String pdfStatus,String errorCode,String versionId,String revision,String exportId,
            Instant createdAt,Instant updatedAt) { }
}
