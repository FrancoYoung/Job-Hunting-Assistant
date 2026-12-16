package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import java.util.*;

public final class ResumeRules {
    private ResumeRules() { }
    public static final Set<String> TEMPLATES = Set.of("minimal", "campus", "technical", "business", "sidebar", "english", "minimal-photo", "campus-photo", "technical-photo", "business-photo", "sidebar-photo");
    public static String layout(String templateId) { return templateId.endsWith("-photo") ? templateId.substring(0, templateId.length() - 6) : templateId; }
    public static boolean photoTemplate(String templateId) { return TEMPLATES.contains(templateId) && templateId.endsWith("-photo"); }
    public static final Set<String> KINDS = Set.of("EDUCATION", "SKILL", "PROJECT", "INTERNSHIP", "RESEARCH", "COMPETITION", "CAMPUS", "HONOR", "CERTIFICATE", "LANGUAGE", "SELF_EVALUATION", "CUSTOM");
    public static Design design(Design value) {
        if (value == null) return new Design("minimal", 1, "#24594b", 11, 1.6, 18);
        if (!TEMPLATES.contains(value.templateId()) || value.templateVersion() != 1 || value.color() == null
                || !value.color().matches("#[0-9a-fA-F]{6}") || value.fontSize() < 9 || value.fontSize() > 14
                || !Double.isFinite(value.lineHeight()) || value.lineHeight() < 1.3 || value.lineHeight() > 2
                || value.margin() < 12 || value.margin() > 28) throw ResumeException.invalid("模板或排版参数无效。");
        if (value.photo() != null) ResumePhotoRules.image(value.photo());
        return value;
    }
    public static void text(String value, int limit, boolean required) {
        if (value == null || (required && value.isBlank()) || value.length() > limit || value.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'))
            throw ResumeException.invalid("字段为空、过长或包含不支持的控制字符。");
    }
    public static void contact(Contact c) {
        if (c == null) throw ResumeException.invalid("请填写联系资料。");
        text(c.name(), 100, false); text(c.phone(), 100, false); text(c.email(), 200, false); text(c.city(), 100, false);
    }
    public static void snapshot(ResumeSnapshot s) {
        if (s == null || !Set.of("zh-CN", "en").contains(s.language() == null ? "" : s.language())) throw ResumeException.invalid("简历或简历语言无效。");
        text(s.resumeId(), 100, true); text(s.versionId(), 100, true); text(s.revision(), 100, true);
        text(s.profileRevision(), 100, true); text(s.targetId(), 100, false); text(s.targetRevision(), 100, false);
        sections(s.sections());
    }
    public static void sections(List<ResumeSnapshot.Section> sections) {
        if (sections == null || sections.isEmpty() || sections.size() > 20) throw ResumeException.invalid("简历需要 1–20 个经历条目。");
        Set<String> ids = new HashSet<>(); int length = 0;
        for (var section : sections) {
            if (section == null || !ids.add(section.sectionId()) || !KINDS.contains(section.kind()) || section.factIds() == null
                    || section.factIds().size() > 30 || section.factIds().stream().anyMatch(Objects::isNull)) throw ResumeException.invalid("经历标识、分类或事实引用无效。");
            text(section.sectionId(), 100, true); text(section.title(), 200, true); text(section.content(), 6000, true);
            text(section.organization(), 200, false); text(section.startDate(), 20, false); text(section.endDate(), 20, false);
            section.factIds().forEach(id -> text(id, 100, true));
            if (!section.startDate().matches("(^$|\\d{4}-(0[1-9]|1[0-2]))") || !section.endDate().matches("(^$|\\d{4}-(0[1-9]|1[0-2]))")
                    || (!section.startDate().isBlank() && !section.endDate().isBlank() && section.startDate().compareTo(section.endDate()) > 0)) throw ResumeException.invalid("经历日期应为 YYYY-MM，且结束时间不早于开始时间。");
            length += section.title().length() + section.content().length();
        }
        if (length > 30000) throw ResumeException.invalid("简历正文总长不能超过 30000 字。");
    }
}
