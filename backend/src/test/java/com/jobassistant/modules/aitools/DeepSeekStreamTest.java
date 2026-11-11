package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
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
        var ai = client(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream"); exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) { out.write(chunk("{\"reply\":\"未完成", null).getBytes(StandardCharsets.UTF_8)); }
        }, 3);
        assertThatThrownBy(() -> ai.stream(List.of(), delta -> {})).isInstanceOf(CopilotException.class);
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
