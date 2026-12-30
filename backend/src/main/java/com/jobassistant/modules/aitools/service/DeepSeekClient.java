package com.jobassistant.modules.aitools.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** No SDK or public dependency changes. Never expose provider response bodies or API keys. */
@Component
public class DeepSeekClient {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DeepSeekClient.class);
    // Thousands of token-sized SSE frames may repeat provider metadata for a short JSON response.
    private static final int MAX_STREAM_CHARS = 8 * 1024 * 1024;
    private static final int MAX_LINE_CHARS = 65_536 + 2; // Includes a possible CRLF.
    private static final int MAX_JSON_CHARS = 64_000;
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r, "deepseek-deadlines"); t.setDaemon(true); return t; });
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
    /** Real provider SSE, with a total deadline including body reads; no artificial typewriter effect. */
    public JsonNode stream(List<Map<String, String>> messages, Consumer<String> replyDelta) {
        if (!configured()) throw new CopilotException(503, "AI_NOT_CONFIGURED", "尚未配置 DeepSeek API 密钥，请在项目本地 .env 中设置 DEEPSEEK_API_KEY 并重启后端。");
        long expiresAt = System.nanoTime() + timeout.toNanos();
        for (int attempt = 1; attempt <= 2; attempt++) {
            var output = streamOnce(messages, replyDelta, expiresAt, attempt);
            if (output != null) return output;
        }
        throw new CopilotException(502, "AI_EMPTY_RESPONSE", "DeepSeek 连续两次返回空白回复，本轮对话未保存，请重新发送。");
    }

    // Only a normally terminated stream with a wholly blank payload returns null.
    // Such a stream never emits a reply delta, so it can be safely retried.
    private JsonNode streamOnce(List<Map<String, String>> messages, Consumer<String> replyDelta, long expiresAt, int attempt) {
        var timedOut = new AtomicBoolean();
        var decoder = new ReplyJsonStream(); var json = new StringBuilder(); boolean decoderFailed = false;
        ScheduledFuture<?> deadline = null;
        try {
            long remaining = expiresAt - System.nanoTime();
            if (remaining <= 0) throw new HttpTimeoutException("Provider timeout");
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofNanos(remaining)).header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of("model", model, "messages", messages,
                    "stream", true, "thinking", Map.of("type", "disabled"), "max_tokens", 6000,
                    "response_format", Map.of("type", "json_object"))))).build();
            var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
            HttpResponse<InputStream> response;
            try { response = pending.get(expiresAt - System.nanoTime(), TimeUnit.NANOSECONDS); }
            catch (TimeoutException e) { pending.cancel(true); throw new HttpTimeoutException("Provider timeout"); }
            try (var body = response.body()) {
                int status = response.statusCode();
                if (status == 401 || status == 403) throw new CopilotException(502, "AI_AUTH_FAILED", "DeepSeek 认证失败，请检查服务端密钥。");
                if (status == 429) throw new CopilotException(503, "AI_RATE_LIMITED", "DeepSeek 请求受限，请稍后重试。");
                if (status != 200) throw new CopilotException(502, "AI_UPSTREAM_FAILED", "DeepSeek 暂时无法完成请求，请稍后重试。");
                if (!response.headers().firstValue("content-type").orElse("").contains("text/event-stream")) throw invalid();
                deadline = DEADLINES.schedule(() -> { timedOut.set(true); try { body.close(); } catch (IOException ignored) { } }, expiresAt - System.nanoTime(), TimeUnit.NANOSECONDS);
                var reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
                boolean stopped = false, done = false; int streamChars = 0;
                for (String line; (line = boundedLine(reader, MAX_STREAM_CHARS - streamChars)) != null;) {
                    streamChars += line.length();
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).strip(); if (data.isEmpty()) continue;
                    if (data.equals("[DONE]")) { done = true; break; }
                    var chunk = mapper.readTree(data); if (chunk.has("error")) throw invalid();
                    var choice = chunk.path("choices").path(0);
                    var content = choice.path("delta").path("content");
                    if (content.isString()) {
                        String part = content.asText();
                        if (json.length() + part.length() > MAX_JSON_CHARS) throw invalid();
                        json.append(part);
                        String delta = "";
                        if (!decoderFailed) {
                            try { delta = decoder.append(part); }
                            catch (CopilotException ignored) { decoderFailed = true; }
                        }
                        if (!delta.isEmpty()) replyDelta.accept(delta);
                    }
                    if (!choice.path("finish_reason").isMissingNode() && !choice.path("finish_reason").isNull()) {
                        if (!choice.path("finish_reason").asText().equals("stop")) throw invalid(); stopped = true;
                    }
                }
                if (timedOut.get()) throw new HttpTimeoutException("Body timeout");
                if (!stopped || !done) throw invalid();
                String payload = json.toString();
                if (payload.isBlank()) {
                    log.warn("DeepSeek returned blank stream content: attempt={}, finish=stop, done=true, contentChars={}", attempt, payload.length());
                    return null;
                }
                var output = mapper.readTree(payload);
                String reply = output == null ? "" : output.path("reply").asText("");
                if (output == null || !output.isObject() || !output.path("reply").isString()
                    || reply.isBlank() || reply.length() > 4000) throw invalid();
                // The complete JSON is authoritative. The incremental extractor is only for live display;
                // a provider may split a valid escape or field sequence across chunks in ways it cannot decode.
                if (!decoderFailed && !decoder.reply().isEmpty() && !reply.equals(decoder.reply())) throw invalid();
                return output;
            }
        } catch (CopilotException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new CopilotException(503, "AI_INTERRUPTED", "请求已中断，原简历保留。"); }
        catch (HttpTimeoutException e) { throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，本次未完成的回复未保存，请重试。"); }
        catch (IOException | ExecutionException e) {
            if (timedOut.get() || e.getCause() instanceof HttpTimeoutException) throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，请重试。");
            throw new CopilotException(502, "AI_CONNECTION_FAILED", "DeepSeek 连接中断，本次未完成的回复未保存，请重试。");
        } catch (RuntimeException e) { throw invalid(); }
        finally { if (deadline != null) deadline.cancel(false); }
    }
    private static String boundedLine(Reader reader, int remainingChars) throws IOException {
        var line = new StringBuilder();
        int limit = Math.min(MAX_LINE_CHARS, remainingChars);
        for (int c; (c = reader.read()) != -1;) {
            if (line.length() >= limit) throw invalid();
            line.append((char)c);
            if (c == '\n') break;
        }
        return line.isEmpty() ? null : line.toString();
    }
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
            return decodeCompletion(bytes);
        } catch (HttpTimeoutException e) { throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，记录已保留，可重试。"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new CopilotException(503, "AI_INTERRUPTED", "AI 请求中断，请重试。"); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof HttpTimeoutException) throw new CopilotException(504, "AI_TIMEOUT", "DeepSeek 响应超时，记录已保留，可重试。");
            throw new CopilotException(502, "AI_CONNECTION_FAILED", "无法连接 DeepSeek，请检查网络后重试。");
        }
        catch (CopilotException e) { throw e; }
        catch (RuntimeException e) { throw invalid(); }
    }
    private JsonNode decodeCompletion(byte[] bytes) {
        if (bytes.length > 512_000) throw CompletionError.TOO_LARGE.failure(bytes.length);
        if (bytes.length == 0) throw CompletionError.EMPTY.failure(0);
        JsonNode envelope;
        try { envelope = mapper.readTree(bytes); }
        catch (JacksonException malformed) { throw CompletionError.ENVELOPE.failure(bytes.length); }
        if (envelope == null || !envelope.path("choices").path(0).isObject())
            throw CompletionError.ENVELOPE.failure(bytes.length);
        var choice = envelope.path("choices").path(0);
        String finish = choice.path("finish_reason").asText("");
        if ("length".equals(finish)) throw CompletionError.TRUNCATED.failure(bytes.length);
        if (!"stop".equals(finish)) throw CompletionError.INCOMPLETE.failure(bytes.length);
        var content = choice.path("message").path("content");
        if (content.isMissingNode() || content.isNull() || (content.isString() && content.asText().isBlank()))
            throw CompletionError.EMPTY.failure(bytes.length);
        if (!content.isString()) throw CompletionError.ENVELOPE.failure(bytes.length);
        JsonNode result;
        try { result = mapper.readTree(content.asText()); }
        catch (JacksonException malformed) { throw CompletionError.MALFORMED_JSON.failure(bytes.length); }
        if (result == null || !result.isObject()) throw CompletionError.NOT_OBJECT.failure(bytes.length);
        return result;
    }
    // Provider values and parser exceptions can contain resume text. Only log the category and byte count.
    private enum CompletionError {
        TOO_LARGE("DeepSeek 返回的数据超过大小限制，请重试。"),
        ENVELOPE("无法读取 DeepSeek 的响应结构，请重试。"),
        TRUNCATED("DeepSeek 的回复达到长度上限，内容被截断，请重试。"),
        INCOMPLETE("DeepSeek 未正常完成回复，请重试。"),
        EMPTY("DeepSeek 返回了空白回复，请重试。"),
        MALFORMED_JSON("DeepSeek 回复的 JSON 格式有误，请重试。"),
        NOT_OBJECT("DeepSeek 的回复缺少所需的 JSON 对象，请重试。");

        private final String message;
        CompletionError(String message) { this.message = message; }
        CopilotException failure(int bytes) {
            log.warn("DeepSeek completion rejected: category={}, responseBytes={}", name(), bytes);
            return new CopilotException(502, "AI_INVALID_RESPONSE", message);
        }
    }
    public static CopilotException invalid() { return new CopilotException(502, "AI_INVALID_RESPONSE", "AI 返回的内容格式无效或不完整，请重试。"); }
}
