package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ImportPreview;
import com.jobassistant.modules.profile.api.ProfileDocument;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.Predicate;

/** Conservative text-to-candidate stage; PDF binary extraction still requires A's dependency change. */
@Service
public class PdfImportService {
    private static final Map<String, ProfileDocument.Module> HEADINGS = Map.ofEntries(
        Map.entry("教育经历", ProfileDocument.Module.EDUCATION), Map.entry("教育背景", ProfileDocument.Module.EDUCATION),
        Map.entry("项目经历", ProfileDocument.Module.PROJECT), Map.entry("课程项目", ProfileDocument.Module.PROJECT),
        Map.entry("实习经历", ProfileDocument.Module.INTERNSHIP), Map.entry("科研经历", ProfileDocument.Module.RESEARCH),
        Map.entry("竞赛经历", ProfileDocument.Module.COMPETITION), Map.entry("校园经历", ProfileDocument.Module.CAMPUS),
        Map.entry("专业技能", ProfileDocument.Module.SKILL), Map.entry("技能", ProfileDocument.Module.SKILL),
        Map.entry("荣誉奖励", ProfileDocument.Module.HONOR), Map.entry("证书", ProfileDocument.Module.CERTIFICATE),
        Map.entry("语言能力", ProfileDocument.Module.LANGUAGE), Map.entry("自我评价", ProfileDocument.Module.SELF_EVALUATION)
    );
    public ImportPreview previewText(String text) {
        if (text == null || text.isBlank() || text.length() > 30000)
            throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_IMPORT_INVALID", "请输入不超过 30000 字的简历文字。");
        var lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        var entries = new ArrayList<ProfileDocument.Experience>();
        ProfileDocument.Module active = null;
        var section = new StringBuilder();
        for (String line : lines) {
            String heading = line.strip().replaceAll("[：:]$", "");
            var module = HEADINGS.get(heading);
            if (module != null) {
                append(entries, active, section.toString());
                active = module; section.setLength(0);
            } else if (active != null) section.append(line).append('\n');
        }
        append(entries, active, section.toString());
        var warnings = new ArrayList<String>();
        warnings.add("所有候选均未确认；原文未明确的信息保持空白，请核对后保存。");
        if (entries.isEmpty()) warnings.add("未识别到独立的经历标题，请在经历库手工录入；原资料未被修改。");
        String name = labelled(lines, "姓名", "姓名", 100, v -> !v.contains(":") && !v.contains("："), warnings);
        String phone = labelled(lines, "手机|电话|联系电话", "联系电话", 100, v -> v.matches("[+\\d() -]{5,100}"), warnings);
        String email = labelled(lines, "邮箱|电子邮箱|Email", "邮箱", 200, v -> v.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"), warnings);
        String city = labelled(lines, "所在城市|现居城市", "所在城市", 100, v -> true, warnings);
        return new ImportPreview(new ProfileDocument.Basics(name, phone, email, city, false), List.copyOf(entries), List.copyOf(warnings));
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
    private void append(List<ProfileDocument.Experience> entries, ProfileDocument.Module module, String text) {
        if (module == null || text.isBlank()) return;
        String original = text.strip();
        if (original.length() > 10000) throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_IMPORT_SECTION_LIMIT", "单个经历段落超过 10000 字，请分段录入。");
        String title = original.lines().findFirst().orElse("");
        if (title.length() > 200) title = title.substring(0, 200);
        entries.add(new ProfileDocument.Experience(UUID.randomUUID().toString(), module, "", title, "", "", "", original,
            false, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.TEXT_IMPORT, original)));
    }
}
