package com.jobassistant.modules.profile.web;

import com.jobassistant.modules.profile.service.ForumService;
import com.jobassistant.shared.api.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("mysql")
@RequestMapping("/api/profile/forum")
public class ForumController {
    private final ForumService service;

    public ForumController(ForumService service) { this.service = service; }

    @GetMapping
    public ApiResponse<List<ForumService.Post>> list(@RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "latest") String view,
            @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(service.list(category, q, page, view));
    }

    @PutMapping("/inbox")
    public ApiResponse<Void> markSeen(@RequestBody List<UUID> ids) {
        service.markSeen(ids);
        return ApiResponse.ok(null);
    }

    @GetMapping("/activity")
    public ApiResponse<ForumService.Activity> activity() { return ApiResponse.ok(service.activity()); }

    @PostMapping("/{id}/reports")
    public ApiResponse<Void> report(@PathVariable UUID id, @RequestBody ForumService.ReportRequest input) {
        service.report(id, input);
        return ApiResponse.ok(null);
    }

    @GetMapping("/reports")
    public ApiResponse<List<ForumService.Report>> reports() { return ApiResponse.ok(service.reports()); }

    @DeleteMapping("/reports/{id}")
    public ApiResponse<Void> dismiss(@PathVariable UUID id) {
        service.dismiss(id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/inbox")
    public ApiResponse<List<ForumService.Notice>> inbox() {
        return ApiResponse.ok(service.inbox());
    }

    @GetMapping("/{id}")
    public ApiResponse<ForumService.ThreadView> thread(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) UUID focus) {
        return ApiResponse.ok(service.thread(id, page, focus));
    }

    @GetMapping("/saved-comments")
    public ApiResponse<List<ForumService.Comment>> saved(@RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(service.savedComments(page));
    }

    @PutMapping("/{id}/comments/{commentId}/reactions/{kind}")
    public ApiResponse<Void> reactComment(@PathVariable UUID id, @PathVariable UUID commentId,
            @PathVariable String kind, @RequestParam boolean enabled) {
        service.reactComment(id, commentId, kind, enabled);
        return ApiResponse.ok(null);
    }

    @PostMapping
    public ApiResponse<String> publish(@RequestBody ForumService.NewPost input) {
        return ApiResponse.ok(service.publish(input));
    }

    @PostMapping("/{id}/comments")
    public ApiResponse<Void> comment(@PathVariable UUID id, @RequestBody ForumService.NewComment input) {
        service.comment(id, input);
        return ApiResponse.ok(null);
    }

    @PutMapping("/{id}/reactions/{kind}")
    public ApiResponse<Void> react(@PathVariable UUID id, @PathVariable String kind, @RequestParam boolean enabled) {
        service.react(id, kind, enabled);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.remove(id, null);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{id}/comments/{commentId}")
    public ApiResponse<Void> deleteComment(@PathVariable UUID id, @PathVariable UUID commentId) {
        service.remove(id, commentId);
        return ApiResponse.ok(null);
    }
}
