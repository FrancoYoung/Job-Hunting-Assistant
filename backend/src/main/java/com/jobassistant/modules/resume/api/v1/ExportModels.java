package com.jobassistant.modules.resume.api.v1;

import java.time.Instant;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

public final class ExportModels {
    private ExportModels() { }
    public record ExportRequest(String versionId, String revision) {
        public ExportRequest { id(versionId, "versionId"); id(revision, "revision"); }
    }
    public record ExportView(String exportId, String resumeId, String versionId, String revision,
            String inputHash, String status, String errorCode, Instant createdAt, Instant updatedAt,
            boolean current, String scope, String pdfSha256) { }
    public record PdfDownload(byte[] bytes, String filename, String sha256) {
        public PdfDownload { bytes = bytes.clone(); }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
}
