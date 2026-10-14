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
        if (categories().stream().anyMatch(c -> id.equals(c.value().parentId())) || records.list(Kind.PROFILE, Posting.class).stream()
                .anyMatch(p -> id.equals(p.value().categoryId()))) throw JobsException.invalid("分类仍被引用，不能删除");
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
        if (kind == Kind.PROFILE ? !"PUBLISHED".equals(status) : !Set.of("ACTIVE", "EXPIRED").contains(status))
            throw JobsException.missing();
        return effective(value);
    }
    public Page<Resource<Posting>> list(Kind kind, String keyword, String category, String direction, String city,
                                        boolean admin, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw JobsException.invalid("分页参数不合法");
        if (admin) access.admin();
        String query = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        var values = records.list(kind, Posting.class).stream().map(this::effective)
                .filter(p -> admin || (kind == Kind.PROFILE ? "PUBLISHED".equals(p.value().status()) : "ACTIVE".equals(p.value().status())))
                .filter(p -> query.isBlank() || (p.value().title() + " " + p.value().company()).toLowerCase(Locale.ROOT).contains(query))
                .filter(p -> category == null || category.isBlank() || category.equals(p.value().categoryId()))
                .filter(p -> direction == null || direction.isBlank() || direction.equals(p.value().directionId()))
                .filter(p -> city == null || city.isBlank() || p.value().conditions() != null && city.equals(p.value().conditions().city()))
                .sorted(Comparator.<Resource<Posting>, Instant>comparing(Resource::updatedAt).reversed().thenComparing(Resource::id)).toList();
        return new Page<>(values.stream().skip((long)(page - 1) * size).limit(size).toList(), values.size(), page, size);
    }
    public Resource<Posting> effective(Resource<Posting> value) {
        var p = value.value();
        if ("ACTIVE".equals(p.status()) && p.validUntil() != null && !p.validUntil().isAfter(Instant.now()))
            return new Resource<>(value.id(), value.revision(), value.updatedAt(), withStatus(p, "EXPIRED"));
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
        if (!Set.of("DRAFT", "PUBLISHED", "ACTIVE", "EXPIRED", "ARCHIVED").contains(Objects.toString(p.status(), "")))
            throw JobsException.invalid("岗位状态不合法");
        boolean published = "PUBLISHED".equals(p.status()) || "ACTIVE".equals(p.status());
        if (kind == Kind.PROFILE) {
            if (Set.of("ACTIVE", "EXPIRED").contains(p.status())) throw JobsException.invalid("画像状态不合法");
            records.get(Kind.CATEGORY, p.categoryId(), Category.class);
        } else if (kind == Kind.RECRUITMENT) {
            if ("PUBLISHED".equals(p.status())) throw JobsException.invalid("招聘状态不合法");
            required(p.company(), "公司", 200);
            if (published) {
                publicOne(Kind.PROFILE, p.directionId());
                if (p.validUntil() == null || !p.validUntil().isAfter(Instant.now())) throw JobsException.invalid("有效职位需要未来的截止时间");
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
                p.requirements(), p.conditions(), status, p.source(), p.sourceUrl(), p.sourceKey(), p.validUntil());
    }
    public static void required(String text, String field, int max) {
        if (text == null || text.isBlank() || text.length() > max) throw JobsException.invalid(field + "不能为空或过长");
    }
    public static void optional(String text, String field, int max) {
        if (text != null && text.length() > max) throw JobsException.invalid(field + "过长");
    }
}
