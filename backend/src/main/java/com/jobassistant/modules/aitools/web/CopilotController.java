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
    private final tools.jackson.databind.ObjectMapper streamMapper = new tools.jackson.databind.ObjectMapper();
    private final ChatService chat;
    private final DeepSeekClient ai;
    private final ScoringService scores;
    private final AiToolsAccountAccess access;
    public CopilotController(ChatService chat, DeepSeekClient ai, ScoringService scores, AiToolsAccountAccess access) { this.chat = chat; this.ai = ai; this.scores = scores; this.access = access; }
    public record Info(boolean configured, String model, String mode, String csrfHeader, String csrfToken, String storageMode, int retentionDays, String promptVersion) { }
    @GetMapping("/session")
    public ApiResponse<Info> session(HttpServletRequest request) {
        owner(request);
        var csrf = (CsrfToken)request.getAttribute(CsrfToken.class.getName());
        return ApiResponse.ok(new Info(ai.configured(), ai.model(), "ACCOUNT_USER", csrf.getHeaderName(), csrf.getToken(),
            chat.storage().persistent() ? "MYSQL" : "MEMORY", chat.retentionDays(), ResumeAgentPrompt.VERSION));
    }
    @PostMapping("/connection-test")
    public ApiResponse<?> connectionTest(HttpServletRequest request) {
        String owner = owner(request);
        var result = ai.complete(java.util.List.of(java.util.Map.of("role", "system", "content", "Return only JSON {\"ok\":true}. This is a connection test with no personal data."),
            java.util.Map.of("role", "user", "content", "Check connection.")));
        if (!result.path("ok").asBoolean()) throw DeepSeekClient.invalid();
        return access.publish(owner, () -> ApiResponse.ok(java.util.Map.of("connected", true, "model", ai.model(), "promptVersion", ResumeAgentPrompt.VERSION)));
    }
    @GetMapping("/conversations")
    public ApiResponse<java.util.List<ConversationSummary>> list(HttpServletRequest request) { return ApiResponse.ok(chat.list(owner(request))); }
    @PostMapping("/conversations")
    public ApiResponse<Conversation> start(HttpServletRequest request, @RequestBody Start input) { return ApiResponse.ok(chat.start(owner(request), input)); }
    @GetMapping("/conversations/{id}")
    public ApiResponse<Conversation> get(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(chat.get(owner(request), id)); }
    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<Conversation> message(HttpServletRequest request, @PathVariable String id, @RequestBody Message message) { return ApiResponse.ok(chat.message(owner(request), id, message)); }
    @PostMapping(value = "/conversations/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public void stream(HttpServletRequest request, HttpServletResponse response, @PathVariable String id, @RequestBody Message message) throws java.io.IOException {
        String owner = owner(request);
        java.util.function.BiConsumer<String, Object> send = (event, data) -> {
            try {
                response.setContentType("text/event-stream;charset=UTF-8"); response.setHeader("X-Accel-Buffering", "no");
                response.getWriter().write("event: " + event + "\ndata: " + streamMapper.writeValueAsString(data) + "\n\n");
                response.getWriter().flush();
                if (response.getWriter().checkError()) throw new java.io.IOException("Client disconnected");
            } catch (java.io.IOException e) { throw new CopilotException(499, "AI_CANCELLED", "连接已断开，未完成回复不会保存。"); }
        };
        try { send.accept("done", chat.streamMessage(owner, id, message, send)); }
        catch (CopilotException e) {
            if (e.status() == 499) return;
            if (response.isCommitted()) send.accept("error", java.util.Map.of("status", e.status(), "code", e.code(), "message", e.getMessage()));
            else {
                response.setStatus(e.status()); response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write(streamMapper.writeValueAsString(ApiResponse.error(e.code(), e.getMessage())));
            }
        }
    }
    @PostMapping("/conversations/{id}/end")
    public ApiResponse<Conversation> finish(HttpServletRequest request, @PathVariable String id) { return ApiResponse.ok(chat.finish(owner(request), id)); }
    @PostMapping("/conversations/{id}/answers/sync")
    public ApiResponse<Conversation> syncAnswers(HttpServletRequest request, @PathVariable String id, @RequestBody AnswerSyncRequest answers) {
        return ApiResponse.ok(chat.syncAnswers(owner(request), id, answers));
    }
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
    @GetMapping("/conversations/{id}/score-panel")
    public ApiResponse<ScoreModels.Panel> scorePanel(HttpServletRequest request, @PathVariable String id) {
        return ApiResponse.ok(scores.panel(owner(request), id));
    }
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
