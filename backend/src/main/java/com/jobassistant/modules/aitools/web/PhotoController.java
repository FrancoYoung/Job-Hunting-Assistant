package com.jobassistant.modules.aitools.web;

import com.jobassistant.modules.aitools.api.PhotoAsset;
import com.jobassistant.modules.aitools.service.PhotoService;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@Profile("local | mysql | account-test")
@RequestMapping("/api/ai-tools/photos")
public class PhotoController {
    private static final String OWNER_ATTRIBUTE = "ai-tools.photo.owner";
    private final PhotoService service;
    private final com.jobassistant.modules.aitools.service.AiToolsAccountAccess access;
    public PhotoController(PhotoService service, com.jobassistant.modules.aitools.service.AiToolsAccountAccess access) { this.service = service; this.access = access; }

    public record SessionInfo(boolean engineAvailable, boolean outfitAvailable, String csrfHeader, String csrfToken, String mode) { }
    public record GenerateRequest(String size, String background, int beauty, String outfit,
                                  Integer outfitScale, Integer outfitX, Integer outfitY) { }

    @GetMapping("/session")
    public ResponseEntity<ApiResponse<SessionInfo>> session(HttpServletRequest request) {
        owner(request);
        CsrfToken csrf = (CsrfToken)request.getAttribute(CsrfToken.class.getName());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(
            new SessionInfo(service.available(), service.formalAvailable(), csrf.getHeaderName(), csrf.getToken(), "ACCOUNT_USER")));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PhotoAsset>>> list(HttpServletRequest request) throws IOException {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(service.list(owner(request))));
    }

    @PostMapping(consumes = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE})
    public ApiResponse<PhotoAsset> upload(HttpServletRequest request) throws IOException {
        byte[] bytes = request.getInputStream().readNBytes(PhotoService.MAX_UPLOAD + 1);
        return ApiResponse.ok(service.upload(owner(request), bytes));
    }

    @PostMapping("/{id}/generate")
    public ApiResponse<PhotoAsset> generate(HttpServletRequest request, @PathVariable String id,
            @RequestBody GenerateRequest options) throws IOException {
        if (options.size() == null || options.background() == null) {
            throw new com.jobassistant.modules.aitools.service.PhotoException(400, "INVALID_OPTIONS", "请选择照片规格和背景。");
        }
        return ApiResponse.ok(service.generate(owner(request), id, options.size(), options.background(), options.beauty(),
            options.outfit(), options.outfitScale() == null ? 100 : options.outfitScale(),
            options.outfitX() == null ? 0 : options.outfitX(), options.outfitY() == null ? 0 : options.outfitY()));
    }

    @PostMapping("/{id}/save")
    public ApiResponse<PhotoAsset> save(HttpServletRequest request, @PathVariable String id) throws IOException {
        return ApiResponse.ok(service.save(owner(request), id));
    }

    @PostMapping("/{id}/editor")
    public ResponseEntity<ApiResponse<tools.jackson.databind.JsonNode>> editor(HttpServletRequest request, @PathVariable String id) throws IOException {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(service.prepareEditor(owner(request), id)));
    }

    @PostMapping("/{id}/editor/render")
    public ApiResponse<PhotoAsset> renderEditor(HttpServletRequest request, @PathVariable String id,
            @RequestBody com.jobassistant.modules.aitools.api.PhotoEdit edit) throws IOException {
        return ApiResponse.ok(service.renderEditor(owner(request), id, edit));
    }

    @DeleteMapping("/{id}/original")
    public ApiResponse<PhotoAsset> deleteOriginal(HttpServletRequest request, @PathVariable String id) throws IOException {
        return ApiResponse.ok(service.deleteOriginal(owner(request), id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(HttpServletRequest request, @PathVariable String id) throws IOException {
        service.delete(owner(request), id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}/images/{kind}")
    public ResponseEntity<byte[]> image(HttpServletRequest request, @PathVariable String id,
            @PathVariable String kind, @RequestParam(defaultValue = "false") boolean download) throws IOException {
        byte[] bytes = service.image(owner(request), id, kind);
        boolean original = kind.equals("original");
        return ResponseEntity.ok().contentType(original ? MediaType.IMAGE_JPEG : MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Disposition", (download ? "attachment" : "inline") + "; filename=\"id-photo-" + kind + (original ? ".jpg" : ".png") + "\"")
            .body(bytes);
    }

    private String owner(HttpServletRequest request) {
        return access.owner();
    }
}
