package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.aitools.api.ScoreModels.Quote;
import com.jobassistant.modules.jobs.api.JobTarget;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

/** Request-local references. Only the resolved original IDs and verbatim quotes enter a report. */
final class ScoreEvidence {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ScoreEvidence.class);
    private record Passage(ResumeSnapshot.Section section, String text) {}
    private record Excerpt(String quoteRef, String text) {}
    private record Paragraph(String sectionRef, String title, String kind, String organization, String startDate,
                             String endDate, List<String> factRefs, List<Excerpt> quotes) {}
    private record Fact(String factRef, String module, String originalText) {}

    private final Map<String, ResumeSnapshot.Section> sections = new LinkedHashMap<>();
    private final Map<String, Passage> passages = new HashMap<>();
    private final Map<String, String> factIds = new LinkedHashMap<>();
    private final List<Paragraph> paragraphs = new ArrayList<>();
    private final List<Fact> facts = new ArrayList<>();

    ScoreEvidence(ChatService.ScoringContext context) {
        var base = context.base();
        var refs = new HashMap<String, String>();
        for (var fact : ModelEvidence.select(context.facts(), base.sections(), "", false)) {
            String ref = "f" + (facts.size() + 1);
            refs.put(fact.factId(), ref);
            factIds.put(ref, fact.factId());
            facts.add(new Fact(ref, fact.module(), fact.originalText()));
        }
        for (var section : base.sections()) {
            String ref = "s" + (sections.size() + 1);
            sections.put(ref, section);
            var linked = section.factIds().stream().map(refs::get).filter(Objects::nonNull).distinct().toList();
            paragraphs.add(new Paragraph(ref, section.title(), section.kind(), section.organization(),
                section.startDate(), section.endDate(), linked, excerpts(section)));
        }
    }

    private List<Excerpt> excerpts(ResumeSnapshot.Section section) {
        var excerpts = new ArrayList<Excerpt>();
        for (var part : section.content().split("\\R+|(?<=[。！？；])|(?<=[.!?;])\\s+")) {
            String text = part.strip();
            for (int start = 0; start < text.length();) {
                int end = Math.min(start + 1000, text.length());
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
                String fragment = text.substring(start, end).strip();
                if (!fragment.isEmpty()) {
                    String ref = "q" + (passages.size() + 1);
                    passages.put(ref, new Passage(section, fragment));
                    excerpts.add(new Excerpt(ref, fragment));
                }
                start = end;
            }
        }
        return excerpts;
    }

    String payload(ObjectMapper mapper, String language, JobTarget target) {
        var data = new LinkedHashMap<String, Object>();
        data.put("resume", Map.of("language", language, "sections", paragraphs));
        data.put("confirmedFacts", facts);
        var requirements = new ArrayList<Map<String, String>>();
        if (target != null) {
            data.put("target", Map.of("title", target.title(), "bonusRequirements", target.bonusRequirements()));
            for (var text : target.coreRequirements()) requirements.add(Map.of("id", "r" + (requirements.size() + 1), "text", text));
        }
        data.put("coreRequirements", requirements);
        return mapper.writeValueAsString(data);
    }

    List<Quote> quotes(JsonNode nodes) {
        if (!nodes.isArray() || nodes.size() > 8) throw invalid("evidence", "引用列表格式有误");
        var result = new ArrayList<Quote>();
        for (var node : nodes) {
            if (node.has("quoteRef")) {
                var passage = passages.get(node.path("quoteRef").asText(""));
                if (passage == null || node.has("sectionId") || node.has("sectionRef") || node.has("quote"))
                    throw invalid("quoteRef", "引用编号与简历原文不一致");
                result.add(new Quote(passage.section().sectionId(), passage.text(), linkedFacts(node, passage.section(), true)));
            } else {
                // A verbatim reply must still match an exact continuous substring in its stated section.
                var section = section(node);
                var quote = node.path("quote");
                if (!quote.isString() || quote.asText().isBlank() || quote.asText().length() > 1000
                        || !section.content().contains(quote.asText())) throw invalid("quote", "引用与简历原文不一致");
                result.add(new Quote(section.sectionId(), quote.asText(), linkedFacts(node, section, node.has("sectionRef"))));
            }
        }
        return List.copyOf(result);
    }

    ResumeSnapshot.Section section(JsonNode node) {
        if (node.has("sectionRef") && !node.has("sectionId")) {
            var section = sections.get(node.path("sectionRef").asText(""));
            if (section != null) return section;
        } else if (!node.has("sectionRef") && node.path("sectionId").isString()) {
            for (var section : sections.values())
                if (section.sectionId().equals(node.path("sectionId").asText())) return section;
        }
        throw invalid("sectionRef", "引用的简历段落不存在");
    }

    List<String> linkedFacts(JsonNode node, ResumeSnapshot.Section section, boolean byRef) {
        if (node.has(byRef ? "factIds" : "factRefs")) throw invalid("factRefs", "经历引用格式不一致");
        var values = node.path(byRef ? "factRefs" : "factIds");
        // Missing links mean no support. They cannot earn evidence or job coverage points.
        if (values.isMissingNode() || values.isNull()) return List.of();
        if (!values.isString() && (!values.isArray() || values.size() > 30))
            throw invalid("factRefs", "经历引用列表格式有误");
        var result = new LinkedHashSet<String>();
        for (var value : values.isString() ? List.of(values) : values) {
            if (!value.isString() || value.asText().isBlank()) throw invalid("factRefs", "经历引用格式有误");
            String id = byRef ? factIds.get(value.asText()) : value.asText();
            if (id == null || !section.factIds().contains(id) || !factIds.containsValue(id))
                throw invalid("factRefs", "引用的经历与简历段落不匹配");
            result.add(id);
        }
        return List.copyOf(result);
    }

    private CopilotException invalid(String field, String reason) {
        log.warn("Score evidence rejected: field={}", field);
        return new CopilotException(502, "AI_INVALID_RESPONSE", "AI 评分中的" + reason + "，请重试评分。");
    }
}
