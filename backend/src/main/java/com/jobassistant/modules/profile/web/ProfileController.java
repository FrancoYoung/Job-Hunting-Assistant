package com.jobassistant.modules.profile.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {
    private final ProfileService profiles;
    private final PreferenceService preferences;
    private final GuestMigrationService migrations;
    private final PdfImportService imports;
    private final PdfUploadService uploads;
    private final PdfOriginalService originals;
    private final ProfileCleanupService cleanup;
    public ProfileController(ProfileService profiles, PreferenceService preferences, GuestMigrationService migrations, PdfImportService imports,
                             PdfUploadService uploads, PdfOriginalService originals, ProfileCleanupService cleanup) {
        this.profiles = profiles; this.preferences = preferences; this.migrations = migrations; this.imports = imports;
        this.uploads = uploads; this.originals = originals; this.cleanup = cleanup;
    }
    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("profile", "B", "SCAFFOLD", List.of("ProfileService", "PdfImportService", "GuestMigrationService", "PreferenceService")));
    }

    public record SaveRequest(@Min(0) long expectedRevision, @NotNull @Valid ProfileDocument document) {}
    public record PreferenceRequest(@Min(0) long expectedRevision, @NotNull @Valid ProfileDocument.Preferences preferences) {}
    public record TextRequest(@NotBlank @Size(max = 30000) String text, boolean useAi) {}

    @GetMapping("/history/{revision}")
    public ApiResponse<ProfileDocument> documentHistory(@PathVariable long revision) {
        return ApiResponse.ok(profiles.history(revision));
    }

    @GetMapping public ApiResponse<ProfileDocument> read() { return ApiResponse.ok(profiles.read()); }
    @PutMapping public ApiResponse<ProfileDocument> save(@Valid @RequestBody SaveRequest request) {
        return ApiResponse.ok(profiles.save(request.document(), request.expectedRevision()));
    }
    @GetMapping("/completeness") public ApiResponse<ProfileCheck> check() { return ApiResponse.ok(profiles.check()); }
    @GetMapping("/snapshot") public ApiResponse<ProfileSnapshot> snapshot() {
        return ApiResponse.ok(profiles.getConfirmedSnapshot(profiles.ownerId()));
    }
    @GetMapping("/snapshots/{revision}") public ApiResponse<ProfileSnapshot> history(@PathVariable long revision) {
        return ApiResponse.ok(profiles.getSnapshotAt(profiles.ownerId(), revision));
    }
    @GetMapping("/confirmed") public ApiResponse<ConfirmedProfile> confirmed() {
        return ApiResponse.ok(profiles.getConfirmedDetails(profiles.ownerId()));
    }
    @GetMapping("/confirmed/{revision}") public ApiResponse<ConfirmedProfile> confirmedAt(@PathVariable long revision) {
        return ApiResponse.ok(profiles.getConfirmedDetailsAt(profiles.ownerId(), revision));
    }
    @GetMapping("/preferences") public ApiResponse<ProfileDocument.Preferences> preferences() { return ApiResponse.ok(profiles.read().preferences()); }
    @PutMapping("/preferences") public ApiResponse<ProfileDocument> savePreferences(@Valid @RequestBody PreferenceRequest request) {
        return ApiResponse.ok(preferences.save(request.preferences(), request.expectedRevision()));
    }
    @PostMapping("/migration/preview") public ApiResponse<ProfileTransferApi.MigrationPreview> preview(@Valid @RequestBody ProfileDocument draft) {
        return ApiResponse.ok(migrations.preview(draft));
    }
    @PostMapping("/migration/confirm") public ApiResponse<ProfileDocument> migrate(@Valid @RequestBody ProfileTransferApi.MigrationRequest request) {
        return ApiResponse.ok(migrations.migrate(request));
    }
    @PostMapping("/imports/text/preview") public ApiResponse<ImportPreview> importText(@Valid @RequestBody TextRequest request) {
        originals.requireCurrentOwner();
        return ApiResponse.ok(imports.previewText(request.text(), request.useAi()));
    }
    /** Raw PDF body avoids changing A-owned multipart configuration. Always bound the read. */
    @PostMapping(value = "/imports/pdf", consumes = MediaType.APPLICATION_PDF_VALUE)
    public ApiResponse<PdfImportResult> upload(HttpServletRequest request,
            @RequestHeader(value = "X-Pdf-Filename", defaultValue = "resume.pdf") String encodedName,
            @RequestHeader(value = "X-Import-Ai", defaultValue = "false") boolean useAi) throws IOException {
        originals.requireCurrentOwner();
        if (request.getContentLengthLong() > PdfTextExtractor.MAX_BYTES)
            throw new ProfileException(HttpStatus.BAD_REQUEST, "PDF_SIZE_LIMIT", "PDF 超过 10 MiB，请压缩文件或手工填写。");
        String name;
        try { name = URLDecoder.decode(encodedName, StandardCharsets.UTF_8); }
        catch (IllegalArgumentException ex) { throw new ProfileException(HttpStatus.BAD_REQUEST, "PDF_FILENAME_INVALID", "文件名编码无效。"); }
        return ApiResponse.ok(uploads.upload(name, request.getInputStream().readNBytes(PdfTextExtractor.MAX_BYTES + 1), useAi));
    }
    @GetMapping("/originals") public ApiResponse<List<PdfOriginal>> originals() { return ApiResponse.ok(originals.list()); }
    @GetMapping("/originals/{importId}/content") public ResponseEntity<byte[]> download(@PathVariable String importId) {
        // Use a fixed ASCII attachment name; untrusted display names never enter response headers.
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=resume.pdf")
            .header("X-Content-Type-Options", "nosniff").body(originals.read(importId));
    }
    @DeleteMapping("/originals/{importId}") public ApiResponse<Void> deleteOriginal(@PathVariable String importId) {
        originals.delete(importId); return ApiResponse.ok(null);
    }
    @DeleteMapping public ApiResponse<Void> delete() { cleanup.cleanupForAccountDeletion(profiles.ownerId()); return ApiResponse.ok(null); }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<ApiResponse<Void>> failedRead(IOException error) {
        return ResponseEntity.badRequest().body(ApiResponse.error("PDF_READ_FAILED", "文件读取失败，当前档案未修改，请重试或手工填写。"));
    }

    @ExceptionHandler(ProfileException.class)
    public ResponseEntity<ApiResponse<Void>> error(ProfileException error) {
        return ResponseEntity.status(error.status()).body(ApiResponse.error(error.code(), error.getMessage()));
    }
    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class, org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<ApiResponse<Void>> invalidRequest(Exception error) {
        return ResponseEntity.badRequest().body(ApiResponse.error("PROFILE_INVALID", "请求格式无效，请检查必填字段和字段长度。"));
    }
}
