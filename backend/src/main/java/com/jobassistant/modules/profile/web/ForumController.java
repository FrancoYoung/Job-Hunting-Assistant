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

    @GetMapping("/inbox")
    public ApiResponse<List<ForumService.Notice>> inbox() {
        return ApiResponse.ok(service.inbox());
    }

    @GetMapping("/{id}")
    public ApiResponse<ForumService.ThreadView> thread(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(service.thread(id, page));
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
