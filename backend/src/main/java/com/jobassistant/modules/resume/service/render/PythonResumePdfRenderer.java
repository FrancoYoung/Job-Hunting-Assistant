package com.jobassistant.modules.resume.service.render;

import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Local macOS adapter. Production OS isolation/memory controls are still deployment-owned. */
@Component
@Profile("mysql")
public class PythonResumePdfRenderer implements ResumePdfRenderer {
    private static final long MAX_PDF = 16L * 1024 * 1024;
    private final Path root;
    private final String python;
    private final Duration timeout;
    // Status polling also inspects frozen resources. Bound those subprocesses separately
    // so callers cannot fan out hashing work or consume the worker's render capacity.
    private final Semaphore identityCapacity = new Semaphore(2);
    private record Request(ResumeDocument document, RenderIdentity expectedIdentity) { }
    private record Response(boolean ok, String code, RenderIdentity identity, String pdfSha256, Integer pages) { }
    private record Result(RenderIdentity identity, RenderedPdf pdf) { }

    public PythonResumePdfRenderer(@Value("${resume.pdf.root:}") String root,
            @Value("${resume.pdf.python:python3}") String python,
            @Value("${resume.pdf.timeout-seconds:50}") long timeoutSeconds) {
        this.root = discoverRoot(root);
        this.python = Objects.requireNonNull(python);
        if (timeoutSeconds < 1 || timeoutSeconds > 60) throw new IllegalArgumentException("PDF deadline must be 1-60 seconds");
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }
    private static Path discoverRoot(String configured) {
        if (configured != null && !configured.isBlank()) return Path.of(configured).toAbsolutePath().normalize();
        Path cwd = Path.of("").toAbsolutePath().normalize();
        for (Path candidate : List.of(cwd, cwd.getParent() == null ? cwd : cwd.getParent())) {
            if (Files.isRegularFile(candidate.resolve("docs/modules/resume/p3/compile_bridge.py"))) return candidate;
        }
        return cwd; // A missing runtime fails on use; it does not prevent manual CRUD from starting.
    }
    @Override public RenderIdentity identity() {
        if (!identityCapacity.tryAcquire()) throw new RenderException("BUSY");
        try { return invoke("identity", null).identity(); }
        finally { identityCapacity.release(); }
    }
    @Override public RenderedPdf render(ResumeDocument document, RenderIdentity expectedIdentity) {
        Objects.requireNonNull(document); Objects.requireNonNull(expectedIdentity);
        return invoke("render", new Request(document, expectedIdentity)).pdf();
    }
    @Override public RenderedPdf render(ResumeDocument document,RenderIdentity identity,byte[] photo){
        PhotoBytes.validate(document.photo(),photo);
        return invoke("render",new Request(document,identity),photo).pdf();
    }

    private Result invoke(String mode, Request request) {
        return invoke(mode,request,null);
    }
    private Result invoke(String mode,Request request,byte[] photo) {
        Path job = null;
        Process process = null;
        Set<ProcessHandle> children = new HashSet<>();
        long deadline = System.nanoTime() + timeout.toNanos();
        boolean restoreInterrupt = false;
        try {
            Path bridge = root.resolve("docs/modules/resume/p3/compile_bridge.py");
            if (!Files.isRegularFile(bridge)) throw new RenderException("RENDERER_UNAVAILABLE");
            Path jobs = root.resolve(".cache/resume-p3/bridge");
            Files.createDirectories(jobs); privateDirectory(jobs);
            job = Files.createTempDirectory(jobs, "job-"); privateDirectory(job);
            if (request != null) {
                byte[] body = ContractJson.write(request).getBytes(StandardCharsets.UTF_8);
                if (body.length > 512 * 1024) throw new RenderException("INVALID_INPUT");
                Files.write(job.resolve("request.json"), body, StandardOpenOption.CREATE_NEW);
            }
            if(photo!=null){PhotoBytes.validate(request.document().photo(),photo);Files.write(job.resolve("photo.png"),photo,StandardOpenOption.CREATE_NEW);}
            Path output = job.resolve("response.json"), diagnostics = job.resolve("diagnostics.txt");
            ProcessBuilder builder = new ProcessBuilder(python, "-B", bridge.toString(), mode,
                "--root", root.toString(), "--workspace", job.toString());
            builder.directory(job.toFile()).redirectOutput(output.toFile()).redirectError(diagnostics.toFile());
            builder.environment().clear();
            builder.environment().putAll(Map.of("PATH", "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/Library/TeX/texbin",
                "HOME", job.toString(), "TMPDIR", job.toString(), "LANG", "en_US.UTF-8", "LC_ALL", "en_US.UTF-8",
                "PYTHONDONTWRITEBYTECODE", "1", "PYTHONNOUSERSITE", "1"));
            process = builder.start();
            process.getOutputStream().close();
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                children.addAll(process.descendants().toList());
                if (System.nanoTime() >= deadline - Math.min(TimeUnit.SECONDS.toNanos(2), timeout.toNanos() / 5))
                    throw new RenderException("TIMEOUT");
                if (size(output) > 32 * 1024 || size(diagnostics) > 128 * 1024) throw new RenderException("RESOURCE_LIMIT");
            }
            if (size(output) > 32 * 1024 || size(diagnostics) > 128 * 1024) throw new RenderException("RESOURCE_LIMIT");
            Response response;
            try { response = ContractJson.read(Files.readString(output, StandardCharsets.UTF_8), Response.class); }
            catch (RuntimeException malformed) { throw new RenderException("RENDERER_UNAVAILABLE"); }
            if (!response.ok()) throw new RenderException(response.code());
            if (process.exitValue() != 0 || response.identity() == null) throw new RenderException("RENDERER_UNAVAILABLE");
            if (request == null) return new Result(response.identity(), null);
            if (!request.expectedIdentity().equals(response.identity())) throw new RenderException("RESOURCE_CHANGED");
            Path pdf = job.resolve("result.pdf");
            if (!Integer.valueOf(1).equals(response.pages()) || !Files.isRegularFile(pdf) || Files.isSymbolicLink(pdf)
                    || size(pdf) < 8 || size(pdf) > MAX_PDF) throw new RenderException("PDF_INVALID");
            byte[] bytes = Files.readAllBytes(pdf);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!hash.equals(response.pdfSha256()) || !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"))
                throw new RenderException("PDF_INVALID");
            return new Result(response.identity(), new RenderedPdf(bytes, hash));
        } catch (InterruptedException interrupted) {
            restoreInterrupt = true; throw new RenderException("CANCELLED");
        } catch (RenderException controlled) {
            throw controlled;
        } catch (Exception unavailable) {
            throw new RenderException("RENDERER_UNAVAILABLE");
        } finally {
            // Keep interruption visible to our caller, but only after children have exited.
            // A restored flag here would make every wait immediately abort during deletion.
            boolean cleanupInterrupted = Thread.interrupted();
            try {
                if (process != null) {
                    children.addAll(process.descendants().toList());
                    // Stop the bridge first so it cannot launch another tool while its descendants are killed.
                    if (process.isAlive()) process.destroyForcibly();
                    children.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
                    for (ProcessHandle child : children) {
                        while (child.isAlive() && System.nanoTime() < deadline) {
                            try { child.onExit().get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS); }
                            catch (InterruptedException interrupted) { cleanupInterrupted = true; }
                            catch (Exception unavailable) { break; }
                        }
                    }
                    while (process.isAlive() && System.nanoTime() < deadline) {
                        try { process.waitFor(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS); }
                        catch (InterruptedException interrupted) { cleanupInterrupted = true; }
                    }
                }
                if (job != null) cleanup(job);
                if ((process != null && process.isAlive()) || children.stream().anyMatch(ProcessHandle::isAlive))
                    throw new RenderException("CLEANUP_FAILED");
            } finally {
                if (restoreInterrupt || cleanupInterrupted) Thread.currentThread().interrupt();
            }
        }
    }
    private static long size(Path path) throws IOException { return Files.exists(path) ? Files.size(path) : 0; }
    private static void privateDirectory(Path path) throws IOException {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
    }
    private static void cleanup(Path directory) {
        try (var files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        } catch (IOException failed) {
            throw new RenderException("CLEANUP_FAILED");
        }
    }
}
