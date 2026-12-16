package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.profile.api.ImportPreview;
import com.jobassistant.modules.profile.api.ProfileDocument;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.util.regex.Pattern;

/** Line ranges always refer to the normalized input, never generated model prose. */
public final class ResumeTextSections {
    private ResumeTextSections() {}
    public record Span(ProfileDocument.Module module, int start, int end) {}
    private static final Map<String, ProfileDocument.Module> HEADINGS = new HashMap<>();
    static {
        add(ProfileDocument.Module.EDUCATION, "教育经历", "教育背景", "教育信息", "education");
        add(ProfileDocument.Module.PROJECT, "项目经历", "项目经验", "课程项目", "项目实践", "projects", "projectexperience");
        add(ProfileDocument.Module.INTERNSHIP, "实习经历", "工作经历", "工作经验", "实习经验", "实习与工作经历", "experience", "workexperience", "internships");
        add(ProfileDocument.Module.RESEARCH, "科研经历", "科研项目", "research");
        add(ProfileDocument.Module.COMPETITION, "竞赛经历", "竞赛获奖");
        add(ProfileDocument.Module.CAMPUS, "校园经历", "校园实践", "学生工作", "社团经历", "社会实践");
        add(ProfileDocument.Module.SKILL, "专业技能", "技能", "技能特长", "技术技能", "skills");
        add(ProfileDocument.Module.HONOR, "荣誉奖励", "荣誉", "获奖情况", "获奖经历");
        add(ProfileDocument.Module.CERTIFICATE, "证书", "资格证书");
        add(ProfileDocument.Module.LANGUAGE, "语言能力");
        add(ProfileDocument.Module.SELF_EVALUATION, "自我评价", "个人总结");
    }
    private static void add(ProfileDocument.Module module, String... names) { for (String name : names) HEADINGS.put(name, module); }
    public static ProfileDocument.Module heading(String value) {
        return HEADINGS.get(value.strip().replaceAll("^[#一二三四五六七八九十、.\\d\\s]+", "").replaceAll("[\\s：:]", "").toLowerCase(Locale.ROOT));
    }
    public static boolean basic(String value) { return value.strip().matches("^(姓名|手机|电话|联系电话|邮箱|电子邮箱|Email|所在城市|现居城市)[ \\t　]*[：:].*$"); }
    public static boolean otherHeading(String value) { return value.strip().replaceAll("[：:]$", "").matches("个人信息|基本信息|联系方式|求职意向|求职目标|其他信息|个人简介"); }
    private static final Pattern DATE = Pattern.compile("(?:19|20)\\d{2}[./年-](?:1[0-2]|0?[1-9])(?:月)?");
    private static boolean titleLike(String line) {
        String s = line.strip().replaceFirst("^\\d+[、.)）]\\s*", "");
        return !s.isEmpty() && s.length() <= 120 && !s.matches("^[•●·▪➢\\-*].*")
            && !s.matches(".*[。；;].*") && !s.matches("^(负责|参与|使用|利用|通过|主要|完成|实现|开发了|设计了|技术栈|项目描述|项目职责|工作内容|项目成果|职责|成果|技能|熟悉|掌握).*");
    }
    public static boolean startsEntry(String line, boolean afterBlank) {
        if (dateOnly(line)) return false;
        if (!titleLike(line)) return false;
        String s = line.strip();
        boolean named = s.matches("^(项目名称|项目名|公司名称|实习单位|学校名称|学校)[：:].+");
        String withoutDate = DATE.matcher(s).replaceAll("").replaceAll("[\\s至今~～—–|/.-]|至|到|present", "");
        return named || (DATE.matcher(s).find() && withoutDate.length() >= 2)
            || s.matches(".*(大学|学院|学校|公司|研究院|系统|平台|项目|实验室)([\\s|｜·：:].*)?$")
            || afterBlank;
    }
    private static boolean dateOnly(String value) {
        return DATE.matcher(value).find() && DATE.matcher(value).replaceAll("").replaceAll("[\\s至今~～—–|/.-]|至|到|present", "").isEmpty();
    }
    public static List<Span> split(String[] lines) {
        var spans = new ArrayList<Span>(); ProfileDocument.Module active = null; int start = -1;
        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i] : "";
            var next = heading(line);
            boolean boundary = i == lines.length || next != null || basic(line) || otherHeading(line);
            if (boundary) {
                if (start >= 0) spans.add(new Span(active, start, i - 1));
                active = next; start = -1;
                continue;
            }
            if (active == null || line.isBlank()) continue;
            boolean boundaryDate = dateOnly(line) && i + 1 < lines.length && heading(lines[i + 1]) == null && startsEntry(lines[i + 1], false);
            if (start >= 0 && !dateOnly(text(lines, start, i - 1)) && (startsEntry(line, i > 0 && lines[i - 1].isBlank()) || boundaryDate)) {
                spans.add(new Span(active, start, i - 1)); start = -1;
            }
            if (start < 0) start = i;
        }
        return spans;
    }
    public static String text(String[] lines, int start, int end) { return String.join("\n", Arrays.copyOfRange(lines, start, end + 1)).strip(); }
    public static ProfileDocument.Experience candidate(String[] lines, Span span) {
        String original = text(lines, span.start(), span.end());
        if (original.length() > 10000) throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_IMPORT_SECTION_LIMIT", "单个经历段落超过 10000 字，请分段录入。");
        String first = original.lines().filter(line -> !dateOnly(line) && !line.isBlank()).findFirst().orElse(original.lines().findFirst().orElse(""));
        String title = DATE.matcher(first).replaceAll("").replaceAll("至今|present", "").replaceFirst("^\\s*\\d+[、.)）]\\s*", "")
            .replaceFirst("^(项目名称|项目名|公司名称|实习单位|学校名称|学校)[：:]\\s*", "").replaceAll("^[\\s~～—–|/.-]+|[\\s~～—–|/.-]+$", "");
        if (title.isBlank()) title = first;
        if (title.length() > 200) title = title.substring(0, 200);
        String organization = "", startDate = "", endDate = "";
        for (String line : original.split("\n")) {
            var organizationMatch = Pattern.compile("^(?:公司名称|实习单位|学校名称|学校|单位|组织)[：:]\\s*(.{1,200})$").matcher(line.strip());
            if (organizationMatch.matches()) organization = organizationMatch.group(1);
            if (startDate.isEmpty() && line.matches(".*(?:至|到|~|～|—|–|-|present|至今).*")) {
                var dates = DATE.matcher(line); if (dates.find()) { startDate = month(dates.group()); if (dates.find()) endDate = month(dates.group()); }
            }
        }
        if (!endDate.isEmpty() && startDate.compareTo(endDate) > 0) { startDate = ""; endDate = ""; }
        return new ProfileDocument.Experience(UUID.randomUUID().toString(), span.module(), "", title, organization, startDate, endDate, original,
            false, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.TEXT_IMPORT, original));
    }
    private static String month(String text) { String[] parts = text.replace('年', '-').replace("月", "").split("[./-]"); return parts[0] + "-" + String.format("%02d", Integer.parseInt(parts[1])); }
    public static List<ImportPreview.Unassigned> unassigned(String[] lines, List<Span> spans) {
        boolean[] covered = new boolean[lines.length];
        for (Span span : spans) for (int i = span.start(); i <= span.end(); i++) covered[i] = true;
        var remaining = new ArrayList<ImportPreview.Unassigned>(); int start = -1; int length = 0;
        for (int i = 0; i <= lines.length; i++) {
            boolean pending = i < lines.length && !covered[i] && !lines[i].isBlank() && heading(lines[i]) == null && !basic(lines[i]) && !otherHeading(lines[i]);
            if (start >= 0 && (!pending || length + (i < lines.length ? lines[i].length() : 0) > 9000)) {
                remaining.add(new ImportPreview.Unassigned(start + 1, i, text(lines, start, i - 1))); start = -1; length = 0;
            }
            if (pending) { if (start < 0) start = i; length += lines[i].length() + 1; }
        }
        return List.copyOf(remaining);
    }
}
