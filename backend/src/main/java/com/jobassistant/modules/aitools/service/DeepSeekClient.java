package com.jobassistant.modules.aitools.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

/** No SDK or public dependency changes. Never expose provider response bodies or API keys. */
@Component
public class DeepSeekClient {
    private final ObjectMapper mapper;
    private final String key;
    private final String model;
    private final URI endpoint;
    private final Duration timeout;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();

    public DeepSeekClient(ObjectMapper mapper, @Value("${aitools.deepseek.api-key:${DEEPSEEK_API_KEY:}}") String key,
            @Value("${aitools.deepseek.model:${DEEPSEEK_MODEL:deepseek-flash}}") String model,
            @Value("${aitools.deepseek.base-url:https://api.deepseek.com}") String base,
            @Value("${aitools.deepseek.timeout-seconds:60}") int seconds) {
        this.mapper = mapper; this.key = key.trim(); this.model = model;
        endpoint = URI.create(base.replaceAll("/+$", "") + "/chat/completions");
        boolean official = "https".equals(endpoint.getScheme()) && "api.deepseek.com".equals(endpoint.getHost())
            && endpoint.getPort() == -1;
        boolean testLoopback = "http".equals(endpoint.getScheme()) && "127.0.0.1".equals(endpoint.getHost());
        if ((!official && !testLoopback) || endpoint.getUserInfo() != null || endpoint.getQuery() != null)
            throw new IllegalArgumentException("DeepSeek must use official HTTPS or an explicit loopback test server");
        timeout = Duration.ofSeconds(Math.clamp(seconds, 1, 120));
    }
    public boolean configured() { return !key.isBlank(); }
    public String model() { return model; }
    public JsonNode complete(List<Map<String, String>> messages) {
        if (!configured()) throw new CopilotException(503, "AI_NOT_CONFIGURED", "尚未配置 DeepSeek API 密钥，请在服务端配置后重试。");
        try {
            String body = mapper.writeValueAsString(Map.of("model", model, "messages", messages,
                "stream", false, "thinking", Map.of("type", "disabled"), "max_tokens", 6000,
                "response_format", Map.of("type", "json_object")));
            var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response;
            try { response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS); }
            catch (TimeoutException e) { pending.cancel(true); throw new HttpTimeoutException("Provider timeout"); }
            byte[] bytes = response.body();
            int status = response.statusCode();
            if (status == 401 || status == 403) throw new CopilotException(502, "AI_AUTH_FAILED", "DeepSeek 认证失败，请检查服务端密钥。");
            if (status == 429) throw new CopilotException(503, "AI_RATE_LIMITED", "DeepSeek 请求受限，请稍后重试。");
            if (status != 200) throw new CopilotException(502, "AI_UPSTREAM_FAILED", "DeepSeek 暂时无法完成请求，请稍后重试。");
            if (bytes.length > 512_000) throw invalid();
            var choice = mapper.readTree(bytes).path("choices").path(0);
            if (!"stop".equals(choice.path("finish_reason").asText())) throw invalid();
            var content = choice.path("message").path("content");
            if (!content.isString() || content.asText().isBlank()) throw invalid();
            var result = mapper.readTree(content.asText());
            if (!result.isObject()) throw invalid();
            return result;
        } catch (HttpTimeoutException e) { throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，记录已保留，可重试。"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new CopilotException(503, "AI_INTERRUPTED", "AI 请求中断，请重试。"); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof HttpTimeoutException) throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，记录已保留，可重试。");
            throw new CopilotException(502, "AI_CONNECTION_FAILED", "无法连接 DeepSeek，请检查网络后重试。");
        }
        catch (CopilotException e) { throw e; }
        catch (RuntimeException e) { throw invalid(); }
    }
    public static CopilotException invalid() { return new CopilotException(502, "AI_INVALID_RESPONSE", "AI 返回的结构无效或不完整，未生成通过候选，请重试。"); }
}
