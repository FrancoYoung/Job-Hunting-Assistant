package com.jobassistant.modules.profile;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.service.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class ResumeImportAiTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final String[] lines = { "个人描述待分类", "项目经历", "选课系统", "负责课程页面。", "图书平台", "负责搜索页面。" };
    private ResumeImportAi client() { return new ResumeImportAi(mapper, "fixture-key", "fixture-model", "http://127.0.0.1:1"); }
    private String candidate(int start, int end, String title) {
        return "{\"module\":\"PROJECT\",\"startLine\":" + start + ",\"endLine\":" + end + ",\"title\":\"" + title + "\",\"organization\":\"\"}";
    }
    @Test void aiBoundariesCreateIndependentUnconfirmedSourceBackedCandidates() {
        var result = client().decode(mapper.readTree("{\"entries\":[" + candidate(3, 4, "选课系统") + "," + candidate(5, 6, "图书平台") + "]}"), lines, ProfileDocument.empty().basics());
        assertThat(result.method()).isEqualTo("AI");
        assertThat(result.experiences()).hasSize(2).allMatch(e -> !e.confirmed());
        assertThat(result.experiences().getFirst().originalText()).isEqualTo("选课系统\n负责课程页面。");
        assertThat(result.unassigned()).hasSize(1);
        assertThat(result.unassigned().getFirst().text()).isEqualTo("个人描述待分类");
    }
    @Test void inventedMetadataOverlappingAndInvalidRangesAreRejected() {
        for (String json : List.of(
            "{\"entries\":[" + candidate(3, 4, "不存在的经历") + "]}",
            "{\"entries\":[" + candidate(3, 4, "选课系统") + "," + candidate(4, 6, "图书平台") + "]}",
            "{\"entries\":[" + candidate(0, 4, "选课系统") + "]}",
            "{\"entries\":[" + candidate(3, 99, "选课系统") + "]}",
            "{\"entries\":[" + candidate(3, 4, "选课系统").replace("PROJECT", "CUSTOM") + "]}")) {
            assertThatThrownBy(() -> client().decode(mapper.readTree(json), lines, ProfileDocument.empty().basics())).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void absentConfigurationFallsBackWithoutLosingTextOrCreatingFacts() {
        var result = new PdfImportService().previewText(String.join("\n", lines), true);
        assertThat(result.method()).isEqualTo("RULES_FALLBACK");
        assertThat(result.experiences()).hasSize(2).allMatch(e -> !e.confirmed());
        assertThat(result.unassigned().getFirst().text()).isEqualTo("个人描述待分类");
    }
    @Test void aLongRuleSectionDoesNotBlockSmartParsingOrDiscardTheExtractedText() {
        String text = "项目经历\n虚构项目\n" + "详细工作记录。\n".repeat(1400);
        var result = new PdfImportService().previewText(text, true);
        assertThat(result.method()).isEqualTo("RULES_FALLBACK");
        assertThat(result.unassigned()).isNotEmpty();
        assertThat(result.unassigned().stream().map(item -> item.text().length()).mapToInt(Integer::intValue).sum()).isGreaterThan(10000);
        assertThat(result.experiences()).isEmpty();
    }
    @Test void realAdapterUsesStructuredProviderResponseAndFallsBackOnMalformedOutput() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var response = new java.util.concurrent.atomic.AtomicReference<>("{\"entries\":[" + candidate(3, 4, "选课系统") + "," + candidate(5, 6, "图书平台") + "]}");
        server.createContext("/chat/completions", exchange -> {
            var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
            assertThat(request.path("messages").path(1).path("content").asText()).contains("3: 选课系统");
            byte[] body = mapper.writeValueAsBytes(Map.of("choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", response.get())))));
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try {
            var ai = new ResumeImportAi(mapper, "fixture-key", "fixture-model", "http://127.0.0.1:" + server.getAddress().getPort());
            var beans = new StaticListableBeanFactory(); beans.addBean("ai", ai);
            var parser = new PdfImportService(beans.getBeanProvider(ResumeImportAi.class));
            assertThat(parser.previewText(String.join("\n", lines), true).method()).isEqualTo("AI");
            response.set("not-json");
            var fallback = parser.previewText(String.join("\n", lines), true);
            assertThat(fallback.method()).isEqualTo("RULES_FALLBACK"); assertThat(fallback.experiences()).hasSize(2);
        } finally { server.stop(0); }
    }
}
