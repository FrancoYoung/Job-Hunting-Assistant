package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ImportPreview;
import com.jobassistant.modules.profile.api.ProfileDocument;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.Predicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

/** Parsing produces review candidates only; it never writes to the experience library. */
@Service
public class PdfImportService {
    private final ResumeImportAi ai;
    public PdfImportService() { this.ai = null; }
    @Autowired public PdfImportService(ObjectProvider<ResumeImportAi> ai) { this.ai = ai.getIfAvailable(); }
    public ImportPreview previewText(String text) {
        if (text == null || text.isBlank() || text.length() > 30000)
            throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_IMPORT_INVALID", "请输入不超过 30000 字的简历文字。");
        var lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        var spans = ResumeTextSections.split(lines);
        var entries = spans.stream().map(span -> ResumeTextSections.candidate(lines, span)).toList();
        var warnings = new ArrayList<String>();
        warnings.add("所有候选均未确认；原文未明确的信息保持空白，请核对后保存。");
        if (entries.isEmpty()) warnings.add("未识别到独立的经历标题，请在经历库手工录入；原资料未被修改。");
        var basics = basics(lines, warnings);
        return new ImportPreview(basics, List.copyOf(entries), List.copyOf(warnings),
            ResumeTextSections.unassigned(lines, spans), "RULES");
    }
    public ImportPreview previewText(String text, boolean useAi) {
        if (!useAi) return previewText(text);
        ImportPreview rules;
        try { rules = previewText(text); }
        catch (ProfileException limit) {
            if (!"PROFILE_IMPORT_SECTION_LIMIT".equals(limit.code())) throw limit;
            String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
            var warnings = new ArrayList<String>();
            var basics = basics(lines, warnings);
            warnings.add("部分段落过长，已保留到待处理内容；请智能拆分或手工分段后核对。");
            rules = new ImportPreview(basics, List.of(), List.copyOf(warnings), ResumeTextSections.unassigned(lines, List.of()), "RULES");
        }
        try {
            if (ai == null || !ai.configured()) throw new IllegalStateException();
            return ai.parse(text, rules.basics());
        } catch (RuntimeException failure) {
            var warnings = new ArrayList<>(rules.warnings());
            warnings.add("智能拆分暂未完成，已保留规则候选和原文；可以重试智能拆分或手动拆分、合并。请核对待处理内容。");
            return new ImportPreview(rules.basics(), rules.experiences(), warnings, rules.unassigned(), "RULES_FALLBACK");
        }
    }
    private ProfileDocument.Basics basics(String[] lines, List<String> warnings) {
        String name = labelled(lines, "姓名", "姓名", 100, v -> !v.contains(":") && !v.contains("："), warnings);
        String phone = labelled(lines, "手机|电话|联系电话", "联系电话", 100, v -> v.matches("[+\\d() -]{5,100}"), warnings);
        String email = labelled(lines, "邮箱|电子邮箱|Email", "邮箱", 200, v -> v.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"), warnings);
        String city = labelled(lines, "所在城市|现居城市", "所在城市", 100, v -> true, warnings);
        return new ProfileDocument.Basics(name, phone, email, city, false);
    }
    private String labelled(String[] lines, String labels, String label, int max, Predicate<String> valid, List<String> warnings) {
        var pattern = Pattern.compile("^(?:" + labels + ")[ \\t\\u3000]*[：:](.*)$");
        var values = new LinkedHashSet<String>();
        boolean invalid = false;
        for (String line : lines) {
            var matcher = pattern.matcher(line.strip());
            if (!matcher.matches()) continue;
            String value = matcher.group(1).strip();
            if (value.isEmpty()) continue;
            if (value.length() > max || !valid.test(value)) invalid = true;
            else values.add(value);
        }
        if (invalid || values.size() > 1) {
            warnings.add(label + "存在多种内容或格式无效，已留空，请手工核对。");
            return "";
        }
        return values.stream().findFirst().orElse("");
    }
}
