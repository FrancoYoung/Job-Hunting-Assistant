package com.jobassistant.modules.jobs.integration;

import com.jobassistant.modules.jobs.service.JobsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import static com.jobassistant.modules.jobs.integration.CampusHttpClient.failure;

@Component
public class OfficialCampusJobsSource implements CampusJobsSource {
    private static final Logger log = LoggerFactory.getLogger(OfficialCampusJobsSource.class);
    private static final Set<String> TME_TYPES = Set.of("10", "20", "30");
    private final CampusHttpClient client;
    private static final List<Source> SOURCES = List.of(
            new Source("TME_CAMPUS", "腾讯音乐", "国内实习／校招", "https://join.tencentmusic.com/campus/"),
            new Source("NETEASE_INTERNS", "网易", "国内实习", "https://hr.163.com/job-list.html?workType=1"),
            new Source("LENOVO_CAMPUS", "联想", "国内应届生校招", "https://talent.lenovo.com.cn/position?projectType=1"));
    private static final Set<String> DOMESTIC = Set.of("北京", "上海", "广州", "深圳", "杭州", "成都", "武汉", "南京", "天津", "合肥", "苏州", "大连", "西安", "南宁", "郑州", "长沙", "兰州", "沈阳", "乌鲁木齐", "惠州", "太原", "昆山", "无锡", "厦门", "哈尔滨", "济南", "南昌", "福州", "重庆", "珠海", "东莞", "青岛", "宁波");

    @Autowired
    public OfficialCampusJobsSource(ObjectMapper mapper) { this(new CampusHttpClient(mapper)); }
    OfficialCampusJobsSource(CampusHttpClient client) { this.client = client; }

    public List<Source> sources() { return SOURCES; }

    public Fetch fetch(String source) {
        var scan = new Scan(source);
        try {
            switch (source) {
                case "TME_CAMPUS" -> tme(scan);
                case "NETEASE_INTERNS" -> netease(scan);
                case "LENOVO_CAMPUS" -> lenovo(scan);
                default -> throw JobsException.invalid("不支持的官方来源");
            }
        } catch (JobsException ex) {
            if (ex.status() != 502) throw ex;
            // Page zero is the Lenovo city dictionary, not a failed listing page.
            scan.failure(ex, scan.page == 0 ? "dictionary" : "list");
            if (scan.page > 0) scan.failedPages++;
        }
        return new Fetch(List.copyOf(scan.values.values()), scan.scanned, scan.bounded,
                scan.failedDetails, scan.failedPages, scan.errorCode);
    }

    /** Per-fetch state. A failed page must not discard earlier pages or successful details. */
    private static final class Scan {
        final String source;
        final Map<String, Vacancy> values = new LinkedHashMap<>();
        int page, scanned, failedDetails, failedPages, consecutiveFailures;
        boolean bounded;
        String errorCode = "";

        Scan(String source) { this.source = source; }

        void failure(JobsException ex, String stage) {
            if ("JOBS_COLLECTION_INTERRUPTED".equals(ex.code())) throw ex;
            if (errorCode.isEmpty()) errorCode = ex.code();
            log.warn("Campus collection source={} stage={} page={} scanned={} code={}",
                    source, stage, page, scanned, ex.code());
        }

        boolean readRow(JsonNode row, Function<JsonNode, Vacancy> parse) {
            scanned++;
            try {
                var vacancy = parse.apply(row);
                if (vacancy != null) values.putIfAbsent(vacancy.id(), vacancy);
                consecutiveFailures = 0;
                return true;
            } catch (JobsException ex) {
                failure(ex, "detail");
                failedDetails++;
                // Don't spend the full detail budget on an outage. Bad individual records are isolated.
                if (CampusHttpClient.stopSource(ex)) return false;
                consecutiveFailures = CampusHttpClient.isTransient(ex.code()) ? consecutiveFailures + 1 : 0;
                return consecutiveFailures < 3;
            }
        }
    }

    private void tme(Scan scan) {
        var attempted = new HashSet<String>();
        for (scan.page = 1; scan.page <= 10; scan.page++) {
            var root = client.request("https://join.tencentmusic.com/api/uc-job/list?page=" + scan.page, null);
            check(root, "200");
            var data = root.path("data");
            var rows = data.path("items");
            array(rows);
            int pages = data.path("_meta").path("page_count").asInt(-1);
            if (pages < 0 || (pages == 0 && !rows.isEmpty())) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            for (var row : rows) {
                if (attempted.size() >= 160) { scan.bounded = true; return; }
                if (!scan.readRow(row, item -> tmeDetail(item, attempted))) return;
            }
            if (scan.page >= pages) return;
            if (scan.page == 10 || attempted.size() >= 160) { scan.bounded = true; return; }
        }
    }

    private Vacancy tmeDetail(JsonNode row, Set<String> attempted) {
        if (!isTmeCampus(row)) return null;
        String id = identifier(text(row, "id"));
        if (!attempted.add(id)) return null;
        var detail = client.request("https://join.tencentmusic.com/api/uc-job/info?id=" + id, null);
        check(detail, "200");
        var item = detail.path("data");
        if (!id.equals(text(item, "id"))) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
        // Recheck the detail so a social job never becomes a campus posting.
        if (!isTmeCampus(item)) return null;
        array(item.path("work_city"));
        var cities = new ArrayList<String>();
        for (var c : item.path("work_city")) cities.add(text(c, "label"));
        return parseTme(item, cities);
    }

    private static boolean isTmeCampus(JsonNode item) {
        String type = text(item, "job_type");
        if (type.isBlank()) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
        return TME_TYPES.contains(type);
    }

    public static Vacancy parseTme(JsonNode row, List<String> cities) {
        String type = text(row, "job_type");
        if (!TME_TYPES.contains(type) || !domesticOnly(cities)) return null;
        String id = identifier(text(row, "id"));
        return new Vacancy(id, text(row, "name"), "腾讯音乐娱乐集团", clean(text(row, "duty")), clean(text(row, "requirement")),
                normalizeCities(cities), type.equals("10") ? "校招应届生" : type.equals("30") ? "日常实习生" : "实习生",
                date(text(row, "date")), "https://join.tencentmusic.com/campus/post-details/?id=" + id);
    }

    private void netease(Scan scan) {
        for (scan.page = 1; scan.page <= 3; scan.page++) {
            var root = client.request("https://hr.163.com/api/hr163/position/queryPage",
                    "{\"currentPage\":" + scan.page + ",\"pageSize\":30,\"workType\":\"1\",\"sortType\":2}");
            check(root, "200"); var data = root.path("data"); array(data.path("list"));
            int pages = data.path("pages").asInt(0);
            if (pages < 1 && data.path("total").asInt(-1) != 0) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            for (var row : data.path("list")) {
                if (!scan.readRow(row, OfficialCampusJobsSource::parseNetease)) return;
            }
            if (scan.page >= pages) return;
            if (scan.page == 3) scan.bounded = true;
        }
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

    private void lenovo(Scan scan) {
        var dict = client.request("https://talent.lenovo.com.cn/gateway/sysDict/all", null); check(dict, "0"); array(dict.path("result"));
        var cities = new HashMap<String, String>();
        for (var group : dict.path("result")) if ("city_portal".equals(text(group, "dictCode")))
            for (var c : group.path("children")) cities.put(text(c, "dictValue"), text(c, "dictName"));
        if (cities.isEmpty()) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
        for (scan.page = 1; scan.page <= 4; scan.page++) {
            var root = client.request("https://talent.lenovo.com.cn/gateway/jobBase/list?projectType=1&pageNum=" + scan.page + "&pageSize=30", null);
            check(root, "0"); var result = root.path("result"); array(result.path("rows"));
            int total = result.path("total").asInt(-1);
            if (total < 0) throw failure("JOBS_SOURCE_SCHEMA_CHANGED");
            for (var row : result.path("rows")) {
                if (!scan.readRow(row, item -> parseLenovo(item, cities))) return;
            }
            if (scan.page * 30 >= total) return;
            if (scan.page == 4) scan.bounded = true;
        }
    }

    public static Vacancy parseLenovo(JsonNode row, Map<String, String> dictionary) {
        if (!"1".equals(text(row, "projectType")) || !"1".equals(text(row, "publishFlag")) || !"1".equals(text(row, "activateFlag"))) return null;
        var cities = Arrays.stream(text(row, "workPlace").split(",")).map(c -> dictionary.getOrDefault(c, "")).toList();
        if (!domesticOnly(cities)) return null;
        String id = identifier(text(row, "id"));
        return new Vacancy(id, text(row, "jobName"), "联想", clean(text(row, "jobDuties")), clean(text(row, "jobRequirement")), normalizeCities(cities),
                "校招应届生", "", "https://talent.lenovo.com.cn/position/detail?id=" + id);
    }

    private static void check(JsonNode root, String code) { if (!code.equals(text(root, "code"))) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); }
    private static void array(JsonNode node) { if (!node.isArray()) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); }
    private static String text(JsonNode row, String field) { return row.path(field).asText(""); }
    private static String identifier(String id) { if (!id.matches("[0-9]{1,15}")) throw failure("JOBS_SOURCE_SCHEMA_CHANGED"); return id; }
    private static String date(String value) { return value.matches("\\d{4}-\\d{2}-\\d{2}.*") ? value.substring(0, 10) : ""; }
    public static String clean(String value) { return value.replaceAll("(?i)<(?:br|/p)[^>]*>", "\n").replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&amp;", "&").strip(); }
    private static List<String> normalizeCities(List<String> cities) { return cities.stream().map(c -> c.strip().replaceFirst("市$", "")).distinct().toList(); }
    private static boolean domesticOnly(List<String> cities) { return !cities.isEmpty() && normalizeCities(cities).stream().allMatch(DOMESTIC::contains); }
}
