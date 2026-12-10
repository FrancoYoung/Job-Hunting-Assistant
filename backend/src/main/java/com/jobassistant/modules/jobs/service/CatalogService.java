package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.time.Instant;
import java.util.*;

@Service
public class CatalogService {
    private final JobRecords records;
    private final JobsAccess access;
    public CatalogService(JobRecords records, JobsAccess access) { this.records = records; this.access = access; }
    public List<Resource<Category>> categories() { return records.list(Kind.CATEGORY, Category.class); }
    public MarketHome marketHome() {
        var active = publicRecords(Kind.RECRUITMENT, Posting.class).stream().map(this::effective)
                .filter(row -> "ACTIVE".equals(row.value().status()))
                .sorted(Comparator.<Resource<Posting>, Instant>comparing(Resource::updatedAt).reversed().thenComparing(Resource::id))
                .toList();
        return MarketHome.from(active, publicRecords(Kind.CATEGORY, Category.class));
    }
    private <T> List<Resource<T>> publicRecords(Kind kind, Class<T> type) {
        return records.store().list(kind).stream().filter(entry -> "PUBLIC".equals(entry.owner()))
                .map(entry -> records.resource(entry, type)).toList();
    }
    public synchronized Resource<Category> saveCategory(String id, long revision, Category value) {
        access.admin();
        if (value == null) throw JobsException.invalid("分类内容不能为空");
        required(value.name(), "分类名称", 80);
        String parent = value.parentId() == null ? "" : value.parentId();
        if (id.equals(parent)) throw JobsException.invalid("分类不能引用自己");
        if (!parent.isBlank()) {
            var category = records.get(Kind.CATEGORY, parent, Category.class).value();
            if (category.parentId() != null && !category.parentId().isBlank()) throw JobsException.invalid("分类最多两层");
            if (categories().stream().anyMatch(c -> id.equals(c.value().parentId()))) throw JobsException.invalid("有子分类时不能移入第二层");
        }
        if (categories().stream().anyMatch(c -> !c.id().equals(id) && c.value().name().equals(value.name().strip())
                && Objects.equals(c.value().parentId(), parent))) throw JobsException.invalid("同级分类名称已存在");
        return records.save(Kind.CATEGORY, id, "PUBLIC", revision, new Category(value.name().strip(), parent), Category.class);
    }
    public synchronized void deleteCategory(String id, long revision) {
        access.admin();
        if (categories().stream().anyMatch(c -> id.equals(c.value().parentId()))
                || records.list(Kind.PROFILE, Posting.class).stream().anyMatch(p -> id.equals(p.value().categoryId()))
                || records.list(Kind.RECRUITMENT, Posting.class).stream().anyMatch(p -> id.equals(p.value().categoryId())))
            throw JobsException.invalid("分类仍被引用，不能删除");
        records.store().delete(Kind.CATEGORY, id, revision);
    }
    public Resource<Posting> save(Kind kind, String id, long revision, Posting posting) {
        access.admin();
        if (kind != Kind.PROFILE && kind != Kind.RECRUITMENT) throw JobsException.invalid("不支持的资源类型");
        validate(posting, kind);
        return records.save(kind, id, "PUBLIC", revision, posting, Posting.class);
    }
    public Resource<Posting> archive(Kind kind, String id, long revision) {
        access.admin();
        var p = records.get(kind, id, Posting.class).value();
        return save(kind, id, revision, withStatus(p, "ARCHIVED"));
    }
    public Resource<Posting> publicOne(Kind kind, String id) {
        var value = records.get(kind, id, Posting.class);
        var status = value.value().status();
        if (kind == Kind.PROFILE ? !"PUBLISHED".equals(status) : !Set.of("ACTIVE", "EXPIRED", "RECHECK").contains(status))
            throw JobsException.missing();
        return effective(value);
    }
    public Page<Resource<Posting>> list(Kind kind, String keyword, String category, String direction, String city,
                                        boolean admin, int page, int size) {
        return list(kind, keyword, category, direction, city, "", admin, page, size);
    }
    public Page<Resource<Posting>> list(Kind kind, String keyword, String category, String direction, String city,
                                        String education, boolean admin, int page, int size) {
        return list(kind, keyword, category, direction, city, education, "", admin, page, size);
    }
    public Page<Resource<Posting>> list(Kind kind, String keyword, String category, String direction, String city,
                                        String education, String employmentType, boolean admin, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw JobsException.invalid("分页参数不合法");
        if (admin) access.admin();
        var values = filteredPostings(kind, keyword, category, direction, city, education, employmentType, admin);
        return new Page<>(values.stream().skip((long)(page - 1) * size).limit(size).toList(), values.size(), page, size);
    }
    List<Resource<Posting>> filteredPostings(Kind kind, String keyword, String category, String direction, String city,
                                             String education, boolean admin) {
        return filteredPostings(kind, keyword, category, direction, city, education, "", admin);
    }
    List<Resource<Posting>> filteredPostings(Kind kind, String keyword, String category, String direction, String city,
                                             String education, String employmentType, boolean admin) {
        String query = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        String typeFilter = employmentType == null ? "" : employmentType.strip();
        var postings = admin ? records.list(kind, Posting.class) : publicRecords(kind, Posting.class);
        return postings.stream().map(this::effective)
                .filter(p -> admin || (kind == Kind.PROFILE ? "PUBLISHED".equals(p.value().status()) : "ACTIVE".equals(p.value().status())))
                .filter(p -> query.isBlank() || (p.value().title() + " " + p.value().company()).toLowerCase(Locale.ROOT).contains(query))
                .filter(p -> category == null || category.isBlank() || category.equals(p.value().categoryId()))
                .filter(p -> direction == null || direction.isBlank() || direction.equals(p.value().directionId()))
                .filter(p -> city == null || city.isBlank() || cityMatches(p.value(), city))
                .filter(p -> education == null || education.isBlank() || (p.value().conditions() != null
                        && Objects.toString(p.value().conditions().education(), "").contains(education.strip())))
                .filter(p -> typeFilter.isBlank() || employmentTypeMatches(p.value(), typeFilter))
                .sorted(Comparator.<Resource<Posting>, Instant>comparing(Resource::updatedAt).reversed().thenComparing(Resource::id)).toList();
    }
    private static boolean employmentTypeMatches(Posting p, String filter) {
        String actual = p.sourceEvidence() == null ? "" : Objects.toString(p.sourceEvidence().employmentType(), "");
        if (actual.isBlank()) actual = Objects.toString(p.title(), "");
        if ("实习".equals(filter) || "实习生".equals(filter)) return actual.contains("实习");
        if ("校招".equals(filter) || "应届".equals(filter) || "应届生".equals(filter))
            return actual.contains("应届") || actual.contains("校招") || (!actual.isBlank() && !actual.contains("实习"));
        return actual.contains(filter);
    }
    public Resource<Posting> effective(Resource<Posting> value) {
        var p = value.value();
        if ("ACTIVE".equals(p.status()) && p.validUntil() != null) {
            if (!p.validUntil().isAfter(Instant.now()))
                return new Resource<>(value.id(), value.revision(), value.updatedAt(), withStatus(p, "EXPIRED"));
            // An explicit employer deadline is the authoritative validity window.
            // The seven-day reviewAfter fallback applies only when no deadline was supplied.
            return value;
        }
        if ("ACTIVE".equals(p.status()) && p.sourceEvidence() != null && p.sourceEvidence().reviewAfter() != null
                && !p.sourceEvidence().reviewAfter().isAfter(Instant.now()))
            return new Resource<>(value.id(), value.revision(), value.updatedAt(), withStatus(p, "RECHECK"));
        return value;
    }
    public void validate(Posting p, Kind kind) {
        if (p == null) throw JobsException.invalid("岗位内容不能为空");
        required(p.title(), "岗位名称", 160);
        if (p.requirements() == null || p.requirements().size() > 100 || p.requirements().stream().anyMatch(Objects::isNull)) throw JobsException.invalid("要求列表不能为空且不能超过100项");
        if (new HashSet<>(p.requirements().stream().map(r -> r.id()).toList()).size() != p.requirements().size())
            throw JobsException.invalid("要求编号重复");
        optional(p.rawJd(), "JD", 15000); optional(p.responsibilities(), "职责", 8000);
        optional(p.company(), "公司", 200);
        optional(p.source(), "来源", 100); optional(p.sourceKey(), "来源标识", 500); optional(p.sourceUrl(), "来源网址", 2000);
        if (p.conditions() == null) throw JobsException.invalid("约束条件应使用空字段表达未知");
        optional(p.conditions().city(), "城市", 200); optional(p.conditions().education(), "学历", 200); optional(p.conditions().grade(), "年级", 200);
        if (!Set.of("DRAFT", "PUBLISHED", "ACTIVE", "EXPIRED", "RECHECK", "ARCHIVED").contains(Objects.toString(p.status(), "")))
            throw JobsException.invalid("岗位状态不合法");
        boolean published = "PUBLISHED".equals(p.status()) || "ACTIVE".equals(p.status());
        if (p.sourceEvidence() != null) validateEvidence(p);
        if (kind == Kind.PROFILE) {
            if (Set.of("ACTIVE", "EXPIRED", "RECHECK").contains(p.status())) throw JobsException.invalid("画像状态不合法");
            records.get(Kind.CATEGORY, p.categoryId(), Category.class);
        } else if (kind == Kind.RECRUITMENT) {
            if ("PUBLISHED".equals(p.status())) throw JobsException.invalid("招聘状态不合法");
            required(p.company(), "公司", 200);
            if (published) {
                publicOne(Kind.PROFILE, p.directionId());
                if (p.validUntil() != null && !p.validUntil().isAfter(Instant.now())) throw JobsException.invalid("招聘截止时间已过");
                if (p.validUntil() == null && (p.sourceEvidence() == null || !p.sourceEvidence().reviewAfter().isAfter(Instant.now())))
                    throw JobsException.invalid("未披露截止时间的职位需要有效的官方来源核验记录");
            }
        }
        if (published && p.requirements().isEmpty()) throw JobsException.invalid("发布前至少填写一项有效能力要求");
        if (p.sourceUrl() != null && !p.sourceUrl().isBlank()) {
            URI url;
            try { url = URI.create(p.sourceUrl()); } catch (IllegalArgumentException e) { throw JobsException.invalid("来源网址不合法"); }
            if (!Set.of("https", "http").contains(Objects.toString(url.getScheme(), "")) || url.getHost() == null || url.getUserInfo() != null)
                throw JobsException.invalid("来源仅支持普通 HTTP/HTTPS 网址");
        }
    }
    public static Posting withStatus(Posting p, String status) {
        return new Posting(p.title(), p.categoryId(), p.directionId(), p.company(), p.responsibilities(), p.rawJd(),
                p.requirements(), p.conditions(), status, p.source(), p.sourceUrl(), p.sourceKey(), p.validUntil(), p.sourceEvidence());
    }
    private void validateEvidence(Posting p) {
        var e = p.sourceEvidence();
        URI url;
        try { url = URI.create(Objects.toString(p.sourceUrl(), "")); } catch (IllegalArgumentException ex) { throw JobsException.invalid("来源网址不合法"); }
        var official = switch (Objects.toString(e.provider(), "")) {
            case "TME_CAMPUS" -> "join.tencentmusic.com/campus/post-details/";
            case "NETEASE_INTERNS" -> "hr.163.com/job-detail.html";
            case "LENOVO_CAMPUS" -> "talent.lenovo.com.cn/position/detail";
            default -> "";
        };
        if (official.isBlank() || !"https".equals(url.getScheme()) || !official.equals(url.getHost() + url.getPath())
                || url.getUserInfo() != null || url.getPort() != -1)
            throw JobsException.invalid("核验记录必须对应已支持的企业官方校招来源");
        if (e.retrievedAt() == null || e.reviewAfter() == null || e.retrievedAt().isAfter(Instant.now().plusSeconds(300))
                || !e.reviewAfter().isAfter(e.retrievedAt()) || e.reviewAfter().isAfter(e.retrievedAt().plusSeconds(7 * 86400L))
                || e.contentHash() == null || !e.contentHash().matches("[a-f0-9]{64}") || e.cities() == null
                || e.cities().size() > 20 || e.cities().stream().anyMatch(c -> c == null || c.isBlank() || c.length() > 40))
            throw JobsException.invalid("来源核验记录不完整或复核周期超过7天");
        optional(e.publishedDate(), "来源发布日期", 10); optional(e.employmentType(), "招聘类型", 40);
    }
    public static boolean cityMatches(Posting p, String city) {
        if (city == null || city.isBlank()) return true;
        String expected = normalizeCity(city);
        return citiesOf(p).contains(expected);
    }
    static List<String> citiesOf(Posting posting) {
        var evidence = posting.sourceEvidence();
        var cities = evidence != null ? evidence.cities()
                : posting.conditions() == null ? List.<String>of()
                : Arrays.asList(Objects.toString(posting.conditions().city(), "").split("[、,，/;；]"));
        if (cities == null) return List.of();
        return cities.stream().map(CatalogService::normalizeCity).filter(city -> !city.isEmpty()).distinct().toList();
    }
    private static String normalizeCity(String city) { return Objects.toString(city, "").strip().replaceFirst("市$", ""); }
    public static void required(String text, String field, int max) {
        if (text == null || text.isBlank() || text.length() > max) throw JobsException.invalid(field + "不能为空或过长");
    }
    public static void optional(String text, String field, int max) {
        if (text != null && text.length() > max) throw JobsException.invalid(field + "过长");
    }
}
