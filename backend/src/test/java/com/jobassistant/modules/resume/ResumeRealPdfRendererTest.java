package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.service.render.*;
import com.jobassistant.modules.resume.service.render.ResumePdfRenderer.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;

/** Explicit real XeLaTeX/OS-isolation checks, never substituted with a fake renderer. */
@EnabledIfEnvironmentVariable(named = "RESUME_PDF_TEST", matches = "true")
class ResumeRealPdfRendererTest {
    final Path root = Path.of("..").toAbsolutePath().normalize();
    final PythonResumePdfRenderer renderer = new PythonResumePdfRenderer(root.toString(), "python3", 50);
    ResumeDocument sample(String name) throws Exception {
        return ContractJson.read(Files.readString(root.resolve("docs/modules/resume/p1/examples/" + name + ".json")), ResumeDocument.class);
    }
    void rejected(String code, String name) throws Exception {
        var identity = renderer.identity(); var input = sample(name);
        assertThatThrownBy(() -> renderer.render(input, identity)).isInstanceOfSatisfying(RenderException.class,
            error -> assertThat(error.code()).isEqualTo(code));
        cleaned();
    }
    void cleaned() throws Exception {
        try (var jobs = Files.list(root.resolve(".cache/resume-p3/bridge"))) { assertThat(jobs).isEmpty(); }
    }
    @Test void realChineseSinglePageCompilesWithFrozenIdentity() throws Exception {
        var identity = renderer.identity(); var result = renderer.render(sample("standard"), identity);
        assertThat(result.bytes()).startsWith((byte) '%', (byte) 'P', (byte) 'D', (byte) 'F');
        assertThat(result.bytes().length).isGreaterThan(1000);
        assertThat(renderer.identity()).isEqualTo(identity); cleaned();
    }
    @Test void overflowIsNotAnExport() throws Exception { rejected("OVERFLOW", "near-overflow"); }
    @Test void unresolvedPhotoDoesNotDisappearSilently() throws Exception { rejected("PHOTO_MISSING", "with-photo"); }
    @Test void frozenSyntheticPhotoCompilesAndMismatchedBytesFail() throws Exception {
        var document=sample("with-photo");var identity=renderer.identity();
        byte[] bytes=Files.readAllBytes(root.resolve("docs/modules/resume/p1/examples/synthetic-photo.png"));
        var result=renderer.render(document,identity,bytes);
        assertThat(result.bytes()).startsWith((byte)'%',(byte)'P',(byte)'D',(byte)'F');
        Path out=root.resolve(".cache/resume-p5/render");Files.createDirectories(out);
        Files.write(out.resolve("synthetic-portrait.pdf"),result.bytes());
        Files.writeString(out.resolve("synthetic-portrait.json"),ContractJson.write(document));
        bytes[0]=0;
        assertThatThrownBy(()->renderer.render(document,identity,bytes)).isInstanceOfSatisfying(RenderException.class,e->assertThat(e.code()).isEqualTo("INVALID_PHOTO"));
        cleaned();
    }
    @Test void fixedMissingGlyphFails() throws Exception { rejected("FONT_MISSING", "missing-glyph"); }
    @Test void staleTemplateIdentityFailsBeforePublishing() throws Exception {
        var current = renderer.identity();
        var previous = new RenderIdentity("0".repeat(64), current.runtimeId(), current.fontHashes(), current.rendererSha256());
        var input = sample("standard");
        assertThatThrownBy(() -> renderer.render(input, previous)).isInstanceOfSatisfying(RenderException.class,
            error -> assertThat(error.code()).isEqualTo("RESOURCE_CHANGED")); cleaned();
    }
}
