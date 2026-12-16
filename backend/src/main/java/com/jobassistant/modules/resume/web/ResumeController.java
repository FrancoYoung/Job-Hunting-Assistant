package com.jobassistant.modules.resume.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.service.*;
import java.util.List;

@RestController
@RequestMapping("/api/resume")
public class ResumeController {
    private final ResumeService resumes;
    private final ResumeVersionService versions;
    private final PdfExportService pdf;
    public ResumeController(ResumeService resumes, ResumeVersionService versions, PdfExportService pdf) { this.resumes = resumes; this.versions = versions; this.pdf = pdf; }
    @GetMapping("/capabilities") public ApiResponse<?> capabilities() { resumes.owner(); return ApiResponse.ok(java.util.Map.of("storageMode", resumes.mode(), "templates", ResumeRules.TEMPLATES)); }
    @GetMapping("/facts") public ApiResponse<?> facts() { return ApiResponse.ok(resumes.facts()); }
    @GetMapping public ApiResponse<?> list() { return ApiResponse.ok(resumes.list()); }
    @PostMapping public ApiResponse<?> create(@RequestBody Create input) { return ApiResponse.ok(resumes.create(input)); }
    @GetMapping("/{id}") public ApiResponse<?> get(@PathVariable String id) { return ApiResponse.ok(resumes.get(id)); }
    @PutMapping("/{id}") public ApiResponse<?> save(@PathVariable String id, @RequestBody Save input) { return ApiResponse.ok(resumes.save(id, input)); }
    @PostMapping("/{id}/confirm") public ApiResponse<?> confirm(@PathVariable String id, @RequestBody Confirm input) { return ApiResponse.ok(versions.confirm(id, input)); }
    @PostMapping("/{id}/restore") public ApiResponse<?> restore(@PathVariable String id, @RequestBody Restore input) { return ApiResponse.ok(resumes.restore(id, input)); }
    @PostMapping("/{id}/copy") public ApiResponse<?> copy(@PathVariable String id, @RequestBody Copy input) { return ApiResponse.ok(resumes.copy(id, input)); }
    @DeleteMapping("/{id}") public ApiResponse<?> delete(@PathVariable String id, @RequestParam long revision) { resumes.delete(id, revision); return ApiResponse.ok(null); }
    @GetMapping("/{id}/versions/{versionId}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String id, @PathVariable String versionId,
                                      @RequestParam(required = false) String expectedRevision,
                                      @RequestParam(defaultValue = "false") boolean currentOnly) {
        var version = resumes.version(id, versionId);
        String revision = version.snapshot().revision();
        if (expectedRevision != null && !expectedRevision.equals(revision)) throw stalePdf();
        var rendered = pdf.renderWithInfo(version);
        // A manual save can change content without changing the version ID during rendering.
        var latest = resumes.get(id);
        boolean current = latest.currentVersionId().equals(versionId);
        if ((currentOnly && !current) || latest.versions().stream().noneMatch(v ->
                v.id().equals(versionId) && v.snapshot().revision().equals(revision))) throw stalePdf();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header("X-Resume-Revision", revision)
                .header("X-Resume-Current", Boolean.toString(current))
                .header("X-Resume-Pages", Integer.toString(rendered.pageCount()))
                .header("X-Resume-Last-Page-Lines", Integer.toString(rendered.lastPageLines()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=resume.pdf").body(rendered.bytes());
    }
    private ResumeException stalePdf() {
        return new ResumeException(409, "RESUME_PDF_STALE", "简历已更新，请重新读取并核对后再下载 PDF。");
    }
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("resume", "D", "SCAFFOLD", List.of("ResumeService", "ResumeGenerationService", "ResumeVersionService", "PdfExportService")));
    }
}
