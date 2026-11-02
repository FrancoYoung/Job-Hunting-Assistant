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
    @GetMapping("/{id}/versions/{versionId}/pdf") public ResponseEntity<byte[]> pdf(@PathVariable String id, @PathVariable String versionId) {
        var bytes = pdf.render(resumes.version(id, versionId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=resume.pdf").body(bytes);
    }
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("resume", "D", "SCAFFOLD", List.of("ResumeService", "ResumeGenerationService", "ResumeVersionService", "PdfExportService")));
    }
}
