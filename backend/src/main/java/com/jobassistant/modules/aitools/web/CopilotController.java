package com.jobassistant.modules.aitools.web;

import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.api.ChangeProposal;
import com.jobassistant.modules.aitools.api.ScoreModels;
import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@Profile("local | mysql | account-test")
@RequestMapping("/api/ai-tools/copilot")
public class CopilotController {
    private final ChatService chat;
    private final DeepSeekClient ai;
    private final ScoringService scores;
    private final AiToolsAccountAccess access;
    public CopilotController(ChatService chat, DeepSeekClient ai, ScoringService scores, AiToolsAccountAccess access) { this.chat = chat; this.ai = ai; this.scores = scores; this.access = access; }
    public record Info(boolean configured, String model, String mode, String csrfHeader, String csrfToken, String storageMode, int retentionDays) { }
    @GetMapping("/session")
    public ApiResponse<Info> session(HttpServletRequest request) {
        owner(request);
        var csrf = (CsrfToken)request.getAttribute(CsrfToken.class.getName());
        return ApiResponse.ok(new Info(ai.configured(), ai.model(), "ACCOUNT_USER", csrf.getHeaderName(), csrf.getToken(),
            chat.storage().persistent() ? "MYSQL" : "MEMORY", chat.retentionDays()));
    }
    @GetMapping("/conversations")
    public ApiResponse<java.util.List<ConversationSummary>> list(HttpServletRequest request) { return ApiResponse.ok(chat.list(owner(request))); }
    @PostMapping("/conversations")
    public ApiResponse<Conversation> start(HttpServletRequest request, @RequestBody Start input) { return ApiResponse.ok(chat.start(owner(request), input)); }
    @GetMapping("/conversations/{id}")
    public ApiResponse<Conversation> get(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(chat.get(owner(request), id)); }
    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<Conversation> message(HttpServletRequest request, @PathVariable String id, @RequestBody Message message) { return ApiResponse.ok(chat.message(owner(request), id, message)); }
    @PostMapping("/conversations/{id}/end")
    public ApiResponse<Conversation> finish(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(chat.finish(owner(request), id)); }
    @PostMapping("/conversations/{id}/analysis")
    public ApiResponse<Conversation> analyze(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(chat.analyze(owner(request), id)); }
    @GetMapping("/proposals/{taskId}")
    public ApiResponse<ChangeProposal> proposal(HttpServletRequest request, @PathVariable String taskId) { return ApiResponse.ok(chat.proposal(owner(request), taskId)); }
    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> delete(HttpServletRequest request, @PathVariable String id) { chat.delete(owner(request), id); return ApiResponse.ok(null); }
    @PostMapping("/conversations/{id}/scores")
    public ApiResponse<ScoreModels.Report> score(HttpServletRequest request, @PathVariable String id, @RequestBody ScoreModels.Request input) {
        return ApiResponse.ok(scores.score(owner(request), id, input));
    }
    @GetMapping("/conversations/{id}/scores")
    public ApiResponse<java.util.List<ScoreModels.Report>> scores(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(scores.list(owner(request), id)); }
    @GetMapping("/scores/{scoreId}")
    public ApiResponse<ScoreModels.Report> score(HttpServletRequest request, @PathVariable String scoreId) { return ApiResponse.ok(scores.get(owner(request), scoreId)); }
    @PostMapping("/scores/{scoreId}/suggestions/{suggestionId}/conversation")
    public ApiResponse<Conversation> optimize(HttpServletRequest request, @PathVariable String scoreId, @PathVariable String suggestionId, @RequestBody ScoreModels.Handoff input) {
        return ApiResponse.ok(scores.optimize(owner(request), scoreId, suggestionId, input));
    }
    private String owner(HttpServletRequest request) {
        return access.owner();
    }
}
