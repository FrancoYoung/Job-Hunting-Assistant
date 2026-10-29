package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.service.render.*;
import com.jobassistant.modules.resume.service.render.ResumePdfRenderer.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

/** Process protocol/lifecycle tests use a declared fake renderer, not a fake PDF acceptance claim. */
class PythonResumePdfRendererTest {
    @TempDir Path root;
    final String hash = "a".repeat(64);
    RenderIdentity identity() {
        return new RenderIdentity(hash, hash, Map.of("cjk-regular.otf", hash, "cjk-bold.otf", hash,
            "latin-regular.otf", hash, "latin-bold.otf", hash), hash);
    }
    ResumeDocument document() throws Exception {
        return ContractJson.read(Files.readString(Path.of("../docs/modules/resume/p1/examples/standard.json")), ResumeDocument.class);
    }
    PythonResumePdfRenderer renderer(String script, long timeout) throws Exception {
        Path bridge = root.resolve("docs/modules/resume/p3/compile_bridge.py");
        Files.createDirectories(bridge.getParent()); Files.writeString(bridge, script);
        return new PythonResumePdfRenderer(root.toString(), "python3", timeout);
    }
    String header() {
        return "import json,sys,os,hashlib\nfrom pathlib import Path\n"
            + "work=Path(sys.argv[sys.argv.index('--workspace')+1])\n"
            + "identity=json.loads('" + ContractJson.write(identity()) + "')\n"
            + "assert 'DB_PASSWORD' not in os.environ and 'TEXINPUTS' not in os.environ\n";
    }
    void cleaned() throws Exception {
        try (var jobs = Files.list(root.resolve(".cache/resume-p3/bridge"))) { assertThat(jobs).isEmpty(); }
    }
    void rejected(String code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(RenderException.class, error -> {
            assertThat(error.code()).isEqualTo(code);
            assertThat(error.getMessage()).doesNotContain(root.toString(), "secret-body");
        });
    }
    @Test void missingBridgeDoesNotPretendTheRendererIsAvailable() {
        var renderer = new PythonResumePdfRenderer(root.toString(), "python3", 5);
        rejected("RENDERER_UNAVAILABLE", renderer::identity);
    }
    @Test void identityAndPdfAreBoundAndPrivateWorkspaceIsCleaned() throws Exception {
        var renderer = renderer(header() + "pdf=b'%PDF-1.7\\ncontrolled-test-protocol-only'\n"
            + "render=sys.argv[1]=='render'\n"
            + "if render: (work/'result.pdf').write_bytes(pdf)\n"
            + "print(json.dumps(dict(ok=True,code=None,identity=identity,pdfSha256=hashlib.sha256(pdf).hexdigest() if render else None,pages=1 if render else None)))\n", 5);
        assertThat(renderer.identity()).isEqualTo(identity());
        var pdf = renderer.render(document(), identity());
        byte[] first = pdf.bytes(); first[0] = 0;
        assertThat(pdf.bytes()[0]).isEqualTo((byte) '%'); cleaned();
    }
    @Test void resourceIdentityMismatchCannotPublishPdf() throws Exception {
        var renderer = renderer(header() + "identity['templateSha256']='b'*64\n"
            + "print(json.dumps(dict(ok=True,code=None,identity=identity,pdfSha256=None,pages=1)))\n", 5);
        var document = document(); rejected("RESOURCE_CHANGED", () -> renderer.render(document, identity())); cleaned();
    }
    @Test void failureDoesNotExposeSourceOrRawDiagnostic() throws Exception {
        var renderer = renderer(header() + "print('secret-body',file=sys.stderr)\n"
            + "print(json.dumps(dict(ok=False,code='OVERFLOW',identity=None,pdfSha256=None,pages=None)))\nsys.exit(2)\n", 5);
        rejected("OVERFLOW", renderer::identity); cleaned();
    }
    @Test void oversizedProtocolOutputIsRejected() throws Exception {
        var renderer = renderer("print('x'*40000)\n", 5);
        rejected("RESOURCE_LIMIT", renderer::identity); cleaned();
    }
    @Test void timeoutTerminatesChildAndCleansPrivateWorkspace() throws Exception {
        var renderer = renderer(header() + "import subprocess,time\n"
            + "child=subprocess.Popen([sys.executable,'-c','import time;time.sleep(30)'])\n"
            + "Path(sys.argv[sys.argv.index('--root')+1],'child.pid').write_text(str(child.pid))\ntime.sleep(30)\n", 1);
        rejected("TIMEOUT", renderer::identity);
        long pid = Long.parseLong(Files.readString(root.resolve("child.pid")));
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse(); cleaned();
    }
    @Test void hashMismatchCannotPublishPdf() throws Exception {
        var renderer = renderer(header() + "(work/'result.pdf').write_bytes(b'%PDF-1.7\\ncontrolled-test-protocol-only')\n"
            + "print(json.dumps(dict(ok=True,code=None,identity=identity,pdfSha256='0'*64,pages=1)))\n", 5);
        var document = document(); rejected("PDF_INVALID", () -> renderer.render(document, identity())); cleaned();
    }
    @Test void interruptionWaitsForChildExitBeforeReportingCleanupAndRestoresInterrupt() throws Exception {
        var renderer = renderer(header() + "import subprocess,time\n"
            + "child=subprocess.Popen([sys.executable,'-c','import time;time.sleep(30)'])\n"
            + "Path(sys.argv[sys.argv.index('--root')+1],'child.pid').write_text(str(child.pid))\ntime.sleep(30)\n", 5);
        var result = new FutureTask<String>(() -> {
            try { renderer.identity(); return "unexpected success"; }
            catch (RenderException error) { return error.code() + ":" + Thread.currentThread().isInterrupted(); }
        });
        Thread worker = new Thread(result); worker.start();
        try {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!Files.exists(root.resolve("child.pid")) && System.nanoTime() < end) Thread.sleep(10);
            assertThat(root.resolve("child.pid")).exists();
            worker.interrupt();
            assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo("CANCELLED:true");
            long pid = Long.parseLong(Files.readString(root.resolve("child.pid")));
            assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse(); cleaned();
        } finally { worker.interrupt(); worker.join(5000); }
    }
    @Test void concurrentIdentityChecksAreBoundedWithoutBlockingRenderAndReleaseCapacity() throws Exception {
        var renderer = renderer(header() + "import time\n"
            + "root=Path(sys.argv[sys.argv.index('--root')+1])\nrender=sys.argv[1]=='render'\n"
            + "if not render:\n (root/('ready-'+work.name)).touch()\n while not (root/'release').exists(): time.sleep(.01)\n"
            + "pdf=b'%PDF-1.7\\ncontrolled-test-protocol-only'\n"
            + "if render: (work/'result.pdf').write_bytes(pdf)\n"
            + "print(json.dumps(dict(ok=True,code=None,identity=identity,pdfSha256=hashlib.sha256(pdf).hexdigest() if render else None,pages=1 if render else None)))\n", 10);
        var calls = Executors.newFixedThreadPool(2);
        try {
            Future<RenderIdentity> first = calls.submit(renderer::identity), second = calls.submit(renderer::identity);
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            long ready;
            do {
                try (var files = Files.list(root)) { ready = files.filter(p -> p.getFileName().toString().startsWith("ready-")).count(); }
                if (ready < 2) Thread.sleep(10);
            } while (ready < 2 && System.nanoTime() < end);
            assertThat(ready).isEqualTo(2);
            rejected("BUSY", renderer::identity);
            assertThat(renderer.render(document(), identity()).bytes()).startsWith((byte)'%',(byte)'P',(byte)'D',(byte)'F');
            Files.createFile(root.resolve("release"));
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(identity());
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(identity());
            assertThat(renderer.identity()).isEqualTo(identity()); cleaned();
        } finally {
            if (!Files.exists(root.resolve("release"))) Files.createFile(root.resolve("release"));
            calls.shutdownNow(); calls.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
