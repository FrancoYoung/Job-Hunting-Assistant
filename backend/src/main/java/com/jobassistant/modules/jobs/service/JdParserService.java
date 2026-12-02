package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.integration.JobsAiClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class JdParserService {
    private final JobRecords records;
    private final JobsAccess access;
    private final JobsAiClient ai;
    private final ObjectMapper mapper;
    private final CatalogService catalog;
    public JdParserService(JobRecords records, JobsAccess access, JobsAiClient ai, ObjectMapper mapper, CatalogService catalog) {
        this.records = records; this.access = access; this.ai = ai; this.mapper = mapper; this.catalog = catalog;
    }
    public Resource<JdDraft> create(String text) {
        String owner = access.owner();
        CatalogService.required(text, "JD 原文", 15000);
        if (text.strip().length() < 10) throw JobsException.invalid("请提供至少10个字符的有效岗位描述");
        var candidate = new Posting("待填写岗位", "", "", "", "", text, List.of(), new Conditions("", "", ""),
                "DRAFT", "JD", "", "", null);
        return records.save(Kind.JD, JobRecords.id(), owner, 0, new JdDraft(text, "DRAFT", "MANUAL", candidate, ""), JdDraft.class);
    }
    public Resource<JdDraft> get(String id) { var entry = records.entry(Kind.JD, id); access.own(entry); return records.resource(entry, JdDraft.class); }
    public Resource<JdDraft> parse(String id, long revision) {
        String owner = access.owner(); var current = get(id);
        if (revision != current.revision()) throw JobsException.conflict();
        try {
            String json = ai.extract("""
                将 JD 提取为对象：title, responsibilities, requirements, conditions。
                title 为岗位名称字符串；responsibilities 为字符串，多项职责用换行分隔，未说明则用空字符串。
                requirements 数组每项含 id(唯一),key(标准能力键),label,group(CORE或BONUS),weight(固定1),requiredLevel(null或1了解/2使用过/3熟练),sourceQuote(原文逐字引文),learningAdvice(空字符串)。
                Java 与 JavaScript 不同；MySQL 使用和索引优化分别建项；不根据职责推断未写出的技能。
                优先项是 BONUS，明确必需是 CORE；没有可计算要求则 requirements=[]。
                conditions 包含 city,education,grade，每项只能取原文原词片段，未说明用空字符串。不可把未知改为不限。
                """, Map.of("rawText", current.value().rawText()));
            var root = mapper.readTree(json);
            if (!root.path("title").isString() || !root.path("requirements").isArray() || !root.path("conditions").isObject())
                throw new IllegalArgumentException("Invalid JD field types");
            var reqs = mapper.readerForListOf(com.jobassistant.modules.jobs.domain.Requirement.class).<List<com.jobassistant.modules.jobs.domain.Requirement>>readValue(root.path("requirements"));
            var conditions = mapper.treeToValue(root.path("conditions"), Conditions.class);
            var candidate = new Posting(root.path("title").asString(), "", "", "", responsibilities(root.path("responsibilities")),
                    current.value().rawText(), reqs, conditions, "DRAFT", "JD", "", "", null);
            verify(candidate, current.value().rawText());
            return records.save(Kind.JD, id, owner, revision, new JdDraft(current.value().rawText(), "NEEDS_CONFIRMATION", ai.version(), candidate, ""), JdDraft.class);
        } catch (JobsException e) {
            if (e.status() == 409) throw e;
            return records.save(Kind.JD, id, owner, revision,
                    new JdDraft(current.value().rawText(), "FAILED", ai.version(), current.value().candidate(), e.code()), JdDraft.class);
        } catch (Exception e) {
            return records.save(Kind.JD, id, owner, revision,
                    new JdDraft(current.value().rawText(), "FAILED", ai.version(), current.value().candidate(), "JOBS_AI_INVALID_OUTPUT"), JdDraft.class);
        }
    }
    private static String responsibilities(JsonNode value) {
        if (value.isString()) return value.asString();
        if (!value.isArray()) throw new IllegalArgumentException("Expected a string or array of duties");
        var lines = new StringJoiner("\n");
        for (var duty : value) {
            if (!duty.isString()) throw new IllegalArgumentException("Expected a string for each duty");
            lines.add(duty.asString());
        }
        return lines.toString();
    }
    public Resource<JdDraft> confirm(String id, long revision, Posting candidate) {
        String owner = access.owner(); var current = get(id);
        if (current.revision() != revision) throw JobsException.conflict();
        verify(candidate, current.value().rawText());
        if (candidate.requirements().isEmpty()) throw new JobsException(422, "JOBS_NO_REQUIREMENTS", "没有有效岗位要求，请补充后确认");
        return records.save(Kind.JD, id, owner, revision,
                new JdDraft(current.value().rawText(), "CONFIRMED", current.value().parser(), candidate, ""), JdDraft.class);
    }
    private void verify(Posting p, String raw) {
        catalog.validate(p, Kind.JD);
        if (!raw.equals(p.rawJd())) throw JobsException.invalid("确认时不得替换原始 JD，请创建新分析");
        for (var r : p.requirements()) {
            if (r.sourceQuote().isBlank() || !raw.contains(r.sourceQuote())) throw JobsException.invalid("每项要求需要可定位的 JD 原文依据");
        }
        if (p.conditions() != null) for (String value : Arrays.asList(p.conditions().city(), p.conditions().education(), p.conditions().grade()))
            if (value != null && !value.isBlank() && !raw.contains(value)) throw JobsException.invalid("约束条件必须来自原文");
    }
}
