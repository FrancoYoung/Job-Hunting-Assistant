package com.jobassistant.modules.jobs.integration;

import com.jobassistant.modules.jobs.service.JobsException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Operator-provided normalized JSON feed, never an arbitrary URL from the browser. */
@Component
public class JsonRecruitmentSource implements RecruitmentSource {
    private final Environment env;
    private final ObjectMapper mapper;
    private HttpClient http;
    private synchronized HttpClient http() {
        if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return http;
    }
    public JsonRecruitmentSource(Environment env, ObjectMapper mapper) { this.env = env; this.mapper = mapper; }
    public String name() { return env.getProperty("JOBS_RECRUITMENT_SOURCE", "UNCONFIGURED"); }
    public boolean configured() { return !env.getProperty("JOBS_RECRUITMENT_ENDPOINT", "").isBlank() && !name().equals("UNCONFIGURED"); }
    public List<Vacancy> fetch() {
        if (!configured()) throw new JobsException(503, "JOBS_SOURCE_NOT_CONFIGURED", "采集来源未配置，请使用手工录入");
        try {
            var uri = URI.create(env.getRequiredProperty("JOBS_RECRUITMENT_ENDPOINT"));
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException("Source must use HTTPS");
            var response = http().send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                if (response.statusCode() != 200) throw new IllegalStateException("Source unavailable");
                var bytes = input.readNBytes(2_000_001);
                if (bytes.length > 2_000_000) throw new IllegalStateException("Source too large");
                var items = mapper.readTree(bytes).path("items");
                if (!items.isArray() || items.size() > 100) throw new IllegalStateException("Expected at most 100 items");
                return mapper.readerForListOf(Vacancy.class).readValue(items);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new JobsException(503, "JOBS_SOURCE_INTERRUPTED", "采集被中断");
        } catch (Exception e) { throw new JobsException(503, "JOBS_SOURCE_UNAVAILABLE", "来源不可访问或数据格式变化，请查看采集记录并手工维护"); }
    }
}
