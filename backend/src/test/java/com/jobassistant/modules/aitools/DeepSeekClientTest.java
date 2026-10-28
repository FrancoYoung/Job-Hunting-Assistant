package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class DeepSeekClientTest {
    @Test void sendsOfficialJsonContractAndSanitizesFailures() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var status = new AtomicInteger(200); var calls = new AtomicInteger(); var mapper = new ObjectMapper();
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet(); var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-only");
            assertThat(request.path("model").asText()).isEqualTo("deepseek-flash");
            assertThat(request.path("response_format").path("type").asText()).isEqualTo("json_object");
            assertThat(request.path("thinking").path("type").asText()).isEqualTo("disabled");
            String content = status.get() == 200 ? mapper.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", "{\"reply\":\"ok\"}"))))) : "secret-provider-body";
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        }); server.start();
        try {
            var base = "http://127.0.0.1:" + server.getAddress().getPort();
            var messages = List.of(Map.of("role", "user", "content", "json reply"));
            var blank = new DeepSeekClient(mapper, "", "deepseek-flash", base, 5);
            assertThatThrownBy(() -> blank.complete(messages)).isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_NOT_CONFIGURED"));
            assertThat(calls.get()).isZero();
            var client = new DeepSeekClient(mapper, "test-only", "deepseek-flash", base, 5);
            assertThat(client.complete(messages).path("reply").asText()).isEqualTo("ok");
            for (int code : List.of(401, 429, 500)) {
                status.set(code); assertThatThrownBy(() -> client.complete(messages)).isInstanceOf(CopilotException.class).hasMessageNotContaining("test-only").hasMessageNotContaining("secret-provider-body");
            }
        } finally { server.stop(0); }
    }
    @Test void emptyMalformedAndTruncatedResponsesFailClosed() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); var mapper = new ObjectMapper();
        var response = new java.util.concurrent.atomic.AtomicReference<>("{}");
        server.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes(); byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        }); server.start();
        try {
            var client = new DeepSeekClient(mapper, "test-only", "deepseek-flash", "http://127.0.0.1:" + server.getAddress().getPort(), 5);
            for (String body : List.of("{}", "not-json", "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{}\"}}]}", "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"\"}}]}")) {
                response.set(body); assertThatThrownBy(() -> client.complete(List.of(Map.of("role", "user", "content", "json"))))
                    .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
            }
        } finally { server.stop(0); }
    }
    @Test void timeoutIsBoundedAndExplicit() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> { try { Thread.sleep(2200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } exchange.close(); }); server.start();
        try {
            var client = new DeepSeekClient(new ObjectMapper(), "test-only", "deepseek-flash", "http://127.0.0.1:" + server.getAddress().getPort(), 1);
            assertThatThrownBy(() -> client.complete(List.of(Map.of("role", "user", "content", "json"))))
                .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_TIMEOUT"));
        } finally { server.stop(0); }
    }
}
