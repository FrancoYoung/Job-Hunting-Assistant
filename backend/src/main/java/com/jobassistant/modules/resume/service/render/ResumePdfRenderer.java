package com.jobassistant.modules.resume.service.render;

import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import java.util.Map;
import java.util.Set;

/** A renderer accepts an immutable structured snapshot, never client-authored TeX or a filesystem path. */
public interface ResumePdfRenderer {
    RenderIdentity identity();
    RenderedPdf render(ResumeDocument document, RenderIdentity expectedIdentity);
    /** Immutable normalized bytes are resolved by D storage, never an external URL or file path. */
    default RenderedPdf render(ResumeDocument document,RenderIdentity identity,byte[] photo){
        if(photo!=null)throw new RenderException("PHOTO_MISSING");return render(document,identity);
    }

    record RenderIdentity(String templateSha256, String runtimeId, Map<String, String> fontHashes, String rendererSha256) {
        public RenderIdentity {
            requireHash(templateSha256); requireHash(runtimeId); requireHash(rendererSha256);
            fontHashes = Map.copyOf(fontHashes);
            if (!fontHashes.keySet().equals(Set.of("cjk-regular.otf", "cjk-bold.otf", "latin-regular.otf", "latin-bold.otf")))
                throw new IllegalArgumentException("Four pinned font faces are required");
            fontHashes.values().forEach(ResumePdfRenderer::requireHash);
        }
    }
    record RenderedPdf(byte[] bytes, String sha256) {
        public RenderedPdf { bytes = bytes.clone(); requireHash(sha256); }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    private static void requireHash(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid render identity");
    }
}
