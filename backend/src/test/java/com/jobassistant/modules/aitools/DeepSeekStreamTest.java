package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class DeepSeekStreamTest {
    final ObjectMapper mapper = new ObjectMapper();
    HttpServer server;
    java.util.concurrent.ExecutorService executor;
    String response;
    @AfterEach void close() { if (server != null) server.stop(0); if (executor != null) executor.shutdownNow(); }
    DeepSeekClient client(com.sun.net.httpserver.HttpHandler handler, int timeout) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool(r -> { var t = new Thread(r); t.setDaemon(true); return t; }); server.setExecutor(executor);
        server.createContext("/chat/completions", handler); server.start();
        return new DeepSeekClient(mapper, "fixture-key", "fixture-model", "http://127.0.0.1:" + server.getAddress().getPort(), timeout);
    }
    String chunk(String content, String finish) {
        var choice = new LinkedHashMap<String, Object>(); choice.put("delta", Map.of("content", content)); choice.put("finish_reason", finish);
        return "data: " + mapper.writeValueAsString(Map.of("choices", List.of(choice))) + "\n\n";
    }
    private void sendStream(HttpExchange exchange, String frames) throws IOException {
        var bytes = frames.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var body = exchange.getResponseBody()) { body.write(bytes); }
    }
    @Test void completeWhitespaceStreamRetriesOnceAndOnlyForwardsTheSuccessfulReply() throws Exception {
        var attempts = new AtomicInteger();
        var ai = client(exchange -> {
            String content = attempts.incrementAndGet() == 1 ? " \n\t " : "{\"reply\":\"请补充交付成果。\"}";
            sendStream(exchange, chunk(content, "stop") + "data: [DONE]\n\n");
        }, 3);

        var visible = new StringBuilder();
        var result = ai.stream(List.of(Map.of("role", "user", "content", "项目经历")), visible::append);

        assertThat(attempts.get()).isEqualTo(2);
        assertThat(result.path("reply").asText()).isEqualTo("请补充交付成果。");
        assertThat(visible.toString()).isEqualTo(result.path("reply").asText());
    }
    @Test void twoCompleteEmptyStreamsReportEmptyResponseAndDoNotSendAThirdRequest() throws Exception {
        var attempts = new AtomicInteger();
        var visible = new StringBuilder();
        var ai = client(exchange -> {
            int attempt = attempts.incrementAndGet();
            sendStream(exchange, chunk(attempt == 1 ? "\n" : "", "stop") + "data: [DONE]\n\n");
        }, 3);

        assertThatThrownBy(() -> ai.stream(List.of(), visible::append))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_EMPTY_RESPONSE"));
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(visible.toString()).isEmpty();
    }
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whitespaceStreamMissingEitherStopOrDoneIsNotRetried(boolean hasStop) throws Exception {
        var attempts = new AtomicInteger();
        var ai = client(exchange -> {
            attempts.incrementAndGet();
            String frames = hasStop ? chunk(" \n", "stop") : chunk(" \n", null) + "data: [DONE]\n\n";
            sendStream(exchange, frames);
        }, 3);

        assertThatThrownBy(() -> ai.stream(List.of(), delta -> {}))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
        assertThat(attempts.get()).isEqualTo(1);
    }
    @Test void deliversRealDeltaBeforeProviderCompletesAndDoesNotExposeJsonOrReasoning() throws Exception {
        var delivered = new CountDownLatch(1); var streamed = new StringBuilder(); var beforeComplete = new java.util.concurrent.atomic.AtomicBoolean();
        var ai = client(exchange -> {
            var input = mapper.readTree(exchange.getRequestBody().readAllBytes());
            assertThat(input.path("stream").asBoolean()).isTrue();
            assertThat(input.path("response_format").path("type").asText()).isEqualTo("json_object");
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream"); exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                out.write(chunk("{\"reply\":\"你好", null).getBytes(StandardCharsets.UTF_8)); out.flush();
                try { beforeComplete.set(delivered.await(2, TimeUnit.SECONDS)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                out.write(chunk("，请确认目标。\",\"intent\":\"CLARIFY\",\"questions\":[]}", "stop").getBytes(StandardCharsets.UTF_8));
                out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            }
        }, 5);
        var result = ai.stream(List.of(Map.of("role", "user", "content", "fixture")), delta -> { streamed.append(delta); delivered.countDown(); });
        assertThat(beforeComplete.get()).isTrue(); assertThat(streamed.toString()).isEqualTo("你好，请确认目标。");
        assertThat(result.path("reply").asText()).isEqualTo(streamed.toString());
    }
    @Test void truncatedStreamAndInvalidCompletionAreNotSuccess() throws Exception {
        var attempts = new AtomicInteger();
        var visible = new StringBuilder();
        var ai = client(exchange -> {
            attempts.incrementAndGet();
            sendStream(exchange, chunk("{\"reply\":\"未完成", null));
        }, 3);
        assertThatThrownBy(() -> ai.stream(List.of(), visible::append))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
        assertThat(visible.toString()).isEqualTo("未完成");
        assertThat(attempts.get()).isEqualTo(1);
    }
    @ParameterizedTest
    @ValueSource(ints = {1, 8})
    void acceptsTheSameLongReplyWithDifferentProviderFrameSizes(int charsPerFrame) throws Exception {
        String reply = "答".repeat(2600);
        String json = mapper.writeValueAsString(Map.of("reply", reply));
        var frames = new StringBuilder();
        for (int offset = 0; offset < json.length(); offset += charsPerFrame) {
            String part = json.substring(offset, Math.min(offset + charsPerFrame, json.length()));
            var frame = Map.of("id", "bbbbbbbb-1111-2222-3333-aaaaaaaaaaaa",
                "object", "chat.completion.chunk", "created", 1795593600, "model", "fixture-model",
                "system_fingerprint", "fp_fixture_stream_frames",
                "choices", List.of(Map.of("index", 0, "delta", Map.of("content", part))));
            frames.append("data: ").append(mapper.writeValueAsString(frame)).append("\n\n");
        }
        frames.append(chunk("", "stop")).append("data: [DONE]\n\n");
        var ai = client(exchange -> sendStream(exchange, frames.toString()), 10);
        var streamed = new StringBuilder();
        var result = ai.stream(List.of(), streamed::append);
        assertThat(result.path("reply").asText()).isEqualTo(reply);
        assertThat(streamed.toString()).isEqualTo(reply);
    }

    @Test void rejectsOversizedAssembledJsonEvenWithShortReplyAndSmallFrames() throws Exception {
        String padding = chunk("a".repeat(16_000), null);
        String frames = chunk("{\"reply\":\"OK\",\"padding\":\"", null) + padding.repeat(4)
            + chunk("\"}", "stop") + "data: [DONE]\n\n";
        var ai = client(exchange -> sendStream(exchange, frames), 5);
        assertThatThrownBy(() -> ai.stream(List.of(), delta -> {}))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
    }

    @Test void rejectsExcessiveCommentTrafficEvenWithSmallJson() throws Exception {
        String comment = ":" + " ".repeat(16_384) + "\n\n";
        String frames = comment.repeat(550) + chunk("{\"reply\":\"OK\"}", "stop") + "data: [DONE]\n\n";
        var ai = client(exchange -> sendStream(exchange, frames), 10);
        assertThatThrownBy(() -> ai.stream(List.of(), delta -> {}))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
    }
    @Test void bodyReadHasDeadlineEvenAfterResponseHeadersArrive() throws Exception {
        var ai = client(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream"); exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) { out.write(": waiting\n\n".getBytes(StandardCharsets.UTF_8)); out.flush(); Thread.sleep(3000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }, 1);
        assertThatThrownBy(() -> ai.stream(List.of(), delta -> {})).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_TIMEOUT"));
    }
}
