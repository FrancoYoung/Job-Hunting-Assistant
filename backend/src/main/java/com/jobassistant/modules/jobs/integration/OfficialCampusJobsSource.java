package com.jobassistant.modules.jobs.integration;

import com.jobassistant.modules.jobs.service.JobsException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

@Component
public class OfficialCampusJobsSource implements CampusJobsSource {
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final List<Source> SOURCES = List.of(
            new Source("TME_CAMPUS", "腾讯音乐", "国内实习／校招", "https://join.tencentmusic.com/campus/"),
            new Source("NETEASE_INTERNS", "网易", "国内实习", "https://hr.163.com/job-list.html?workType=1"),
            new Source("LENOVO_CAMPUS", "联想", "国内应届生校招", "https://talent.lenovo.com.cn/position?projectType=1"));
    private static final Set<String> DOMESTIC = Set.of("北京", "上海", "广州", "深圳", "杭州", "成都", "武汉", "南京", "天津", "合肥", "苏州", "大连", "西安", "南宁", "郑州", "长沙", "兰州", "沈阳", "乌鲁木齐", "惠州", "太原", "昆山", "无锡", "厦门", "哈尔滨", "济南", "南昌", "福州", "重庆", "珠海", "东莞", "青岛", "宁波");
    public OfficialCampusJobsSource(ObjectMapper mapper) { this.mapper = mapper; }
    public List<Source> sources() { return SOURCES; }
    public Fetch fetch(String source) {
        return switch (source) {
            case "TME_CAMPUS" -> tme();
            case "NETEASE_INTERNS" -> netease();
            case "LENOVO_CAMPUS" -> lenovo();
            default -> throw JobsException.invalid("不支持的官方来源");
        };
    }
    private Fetch tme() {
        var values = new LinkedHashMap<String, Vacancy>(); int scanned = 0; boolean bounded = false;
        for (int page = 1; page <= 10; page++) {
            var root = request("https://join.tencentmusic.com/api/uc-job/list?page=" + page, null);
            check(root, "200"); var data = root.path("data"); array(data.path("items"));
            for (var row : data.path("items")) {
                scanned++;
                if (values.size() >= 160 || !Set.of("10", "20", "30").contains(text(row, "job_type"))) continue;
                var id = identifier(text(row, "id"));
                var detail = request("https://join.tencentmusic.com/api/uc-job/info?id=" + id, null);
                check(detail, "200"); var item = detail.path("data");
                // Recheck type from detail as well as list; never turn a social job into campus recruitment.
                if (!Set.of("10", "20", "30").contains(text(item, "job_type"))) continue;
                var cities = new ArrayList<String>();
                for (var c : item.path("work_city")) cities.add(text(c, "label"));
                var v = parseTme(item, cities);
                if (v != null) values.putIfAbsent(v.id(), v);
            }
            int pages = data.path("_meta").path("page_count").asInt(0);
            if (pages < 1) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            if (page >= pages) break;
            if (page == 10) bounded = true;
        }
        return new Fetch(List.copyOf(values.values()), scanned, bounded || values.size() >= 160);
    }
    public static Vacancy parseTme(JsonNode row, List<String> cities) {
        String type = text(row, "job_type");
        if (!Set.of("10", "20", "30").contains(type) || !domesticOnly(cities)) return null;
        String id = identifier(text(row, "id"));
        return new Vacancy(id, text(row, "name"), "腾讯音乐娱乐集团", clean(text(row, "duty")), clean(text(row, "requirement")),
                normalizeCities(cities), type.equals("10") ? "校招应届生" : type.equals("30") ? "日常实习生" : "实习生",
                date(text(row, "date")), "https://join.tencentmusic.com/campus/post-details/?id=" + id);
    }
    private Fetch netease() {
        var vacancies = new LinkedHashMap<String, Vacancy>(); int scanned = 0; int pages = 0;
        for (int page = 1; page <= 3; page++) {
            var root = request("https://hr.163.com/api/hr163/position/queryPage",
                    "{\"currentPage\":" + page + ",\"pageSize\":30,\"workType\":\"1\",\"sortType\":2}");
            check(root, "200"); var data = root.path("data"); array(data.path("list"));
            pages = data.path("pages").asInt(0);
            if (pages < 1 && data.path("total").asInt(-1) != 0) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            for (var row : data.path("list")) { scanned++; var v = parseNetease(row); if (v != null) vacancies.putIfAbsent(v.id(), v); }
            if (page >= pages) break;
        }
        return new Fetch(List.copyOf(vacancies.values()), scanned, pages > 3);
    }
    public static Vacancy parseNetease(JsonNode row) {
        if (!"1".equals(text(row, "workType"))) return null;
        var cities = new ArrayList<String>(); for (var c : row.path("workPlaceNameList")) cities.add(c.asText());
        if (!domesticOnly(cities)) return null;
        String id = identifier(text(row, "id"));
        long updated = row.path("updateTime").asLong(0);
        return new Vacancy(id, text(row, "name"), "网易", clean(text(row, "description")), clean(text(row, "requirement")),
                normalizeCities(cities), "实习生", updated > 0 ? Instant.ofEpochMilli(updated).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString() : "",
                "https://hr.163.com/job-detail.html?id=" + id);
    }
    private Fetch lenovo() {
        var dict = request("https://talent.lenovo.com.cn/gateway/sysDict/all", null); check(dict, "0"); array(dict.path("result"));
        var cities = new HashMap<String, String>();
        for (var group : dict.path("result")) if ("city_portal".equals(text(group, "dictCode")))
            for (var c : group.path("children")) cities.put(text(c, "dictValue"), text(c, "dictName"));
        if (cities.isEmpty()) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
        var vacancies = new LinkedHashMap<String, Vacancy>(); int scanned = 0, total = 0;
        for (int page = 1; page <= 4; page++) {
            var root = request("https://talent.lenovo.com.cn/gateway/jobBase/list?projectType=1&pageNum=" + page + "&pageSize=30", null);
            check(root, "0"); var result = root.path("result"); array(result.path("rows")); total = result.path("total").asInt(-1);
            if (total < 0) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            for (var row : result.path("rows")) { scanned++; var v = parseLenovo(row, cities); if (v != null) vacancies.putIfAbsent(v.id(), v); }
            if (page * 30 >= total) break;
        }
        return new Fetch(List.copyOf(vacancies.values()), scanned, total > 120);
    }
    public static Vacancy parseLenovo(JsonNode row, Map<String, String> dictionary) {
        if (!"1".equals(text(row, "projectType")) || !"1".equals(text(row, "publishFlag")) || !"1".equals(text(row, "activateFlag"))) return null;
        var cities = Arrays.stream(text(row, "workPlace").split(",")).map(c -> dictionary.getOrDefault(c, "")).toList();
        if (!domesticOnly(cities)) return null;
        String id = identifier(text(row, "id"));
        return new Vacancy(id, text(row, "jobName"), "联想", clean(text(row, "jobDuties")), clean(text(row, "jobRequirement")), normalizeCities(cities),
                "校招应届生", "", "https://talent.lenovo.com.cn/position/detail?id=" + id);
    }
    private JsonNode request(String url, String body) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json").header("User-Agent", "JobAssistant-PublicCampusCollector/1.0")
                .header("portal-type", "PC");
        if (body != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        try {
            var response = http.send(builder.build(), ignored -> new LimitedBody());
            if (response.statusCode() != 200) throw failure("JOBS_SOURCE_HTTP_" + response.statusCode());
            return mapper.readTree(new String(response.body(), StandardCharsets.UTF_8));
        } catch (JobsException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw failure("JOBS_COLLECTION_INTERRUPTED"); }
        catch (Exception e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) if (cause instanceof JobsException jobs) throw jobs;
            throw failure("JOBS_SOURCE_UNAVAILABLE");
        }
    }
    /** Keep the body bounded while receiving it, so the request timeout covers body completion too. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody() { return body; }
        public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        public void onNext(List<ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > 2_000_000 - bytes.size()) { subscription.cancel(); body.completeExceptionally(failure("JOBS_SOURCE_TOO_LARGE")); return; }
                byte[] part = new byte[buffer.remaining()]; buffer.get(part); bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { body.completeExceptionally(error); }
        public void onComplete() { body.complete(bytes.toByteArray()); }
    }
    private static void check(JsonNode root, String code) { if (!code.equals(text(root, "code"))) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); }
    private static void array(JsonNode node) { if (!node.isArray()) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); }
    private static JobsException failure(String code) { return new JobsException(502, code, "官方来源暂不可用，请查看采集记录并稍后重试"); }
    private static String text(JsonNode row, String field) { return row.path(field).asText(""); }
    private static String identifier(String id) { if (!id.matches("[0-9]{1,15}")) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); return id; }
    private static String date(String value) { return value.matches("\\d{4}-\\d{2}-\\d{2}.*") ? value.substring(0, 10) : ""; }
    public static String clean(String value) { return value.replaceAll("(?i)<(?:br|/p)[^>]*>", "\n").replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&amp;", "&").strip(); }
    private static List<String> normalizeCities(List<String> cities) { return cities.stream().map(c -> c.strip().replaceFirst("市$", "")).distinct().toList(); }
    private static boolean domesticOnly(List<String> cities) { return !cities.isEmpty() && normalizeCities(cities).stream().allMatch(DOMESTIC::contains); }
}
