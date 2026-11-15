package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.domain.Requirement;
import com.jobassistant.modules.jobs.integration.CampusJobsSource.Vacancy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/** Conservative rules, no generated experience or inferred graduation year. */
public final class CampusJobNormalizer {
    private CampusJobNormalizer() {}
    public static final Instant DEFAULT_VALID_UNTIL = Instant.parse("2027-02-10T23:59:59Z");
    public record Role(String id, String label, String category, String categoryName) {}
    public static Role role(String title) {
        if (title.matches(".*(硬件|电气|机械|散热|电源|射频|声学|光学|固件|嵌入式|天线|芯片|电路|逻辑技术|工业设计|包装设计).*")) return null;
        if (title.matches(".*(算法|机器学习|深度学习|人工智能|大模型|自然语言|计算机视觉|推荐系统).*")) return role("machine-learning", "机器学习与算法", "data", "数据与智能");
        if (title.matches(".*(数据开发|数据工程|大数据开发|数仓).*")) return role("data-engineering", "数据工程", "data", "数据与智能");
        if (title.matches(".*(数据分析|商业分析|经营分析|数据运营).*")) return role("data-analysis", "数据分析", "data", "数据与智能");
        if (title.matches(".*(前端|Web开发|web开发).*")) return role("frontend", "前端开发", "engineering", "软件与工程");
        if (title.matches(".*(移动客户端|Android|iOS|客户端开发).*")) return role("mobile", "客户端开发", "engineering", "软件与工程");
        if (title.matches(".*(测试|质量保障).*")) return role("testing", "软件测试", "engineering", "软件与工程");
        if (title.matches(".*(后端|后台|软件开发|软件工程|软件研发|C\\+\\+开发|Java开发|服务端|应用开发).*")) return role("backend", "软件开发", "engineering", "软件与工程");
        if (title.matches(".*(产品经理|产品策划|产品助理).*")) return role("product", "产品管理", "business", "产品与商业");
        if (title.matches(".*(人力|HR|招聘).*")) return role("hr", "人力资源", "business", "产品与商业");
        if (title.matches(".*(设计|交互|美术|视觉).*")) return role("design", "设计", "business", "产品与商业");
        if (title.matches(".*(市场|营销|商务|品牌).*")) return role("marketing", "市场营销", "business", "产品与商业");
        if (title.matches(".*运营.*")) return role("operations", "运营", "business", "产品与商业");
        return null;
    }
    private static Role role(String id, String label, String category, String categoryName) { return new Role(id, label, category, categoryName); }
    private record Skill(String key, String label, String regex) {}
    private static final List<Skill> SKILLS = List.of(
            new Skill("programming", "编程语言（按原文列举选项核对）", "(?i)(?<![A-Za-z0-9_])(?:Java|Python|C\\+\\+|C#|Golang|Go|JavaScript|TypeScript|Kotlin|Swift)(?![A-Za-z0-9_])"),
            new Skill("sql", "SQL 与数据查询", "(?i)\\bSQL\\b|MySQL|SQL Server"),
            new Skill("linux", "Linux 系统", "(?i)Linux"),
            new Skill("data-structures", "数据结构与算法基础", "数据结构|算法基础"),
            new Skill("web", "Web 开发", "(?i)HTML|CSS|Vue|React|前端开发"),
            new Skill("machine-learning", "机器学习", "机器学习|深度学习|(?i:PyTorch|TensorFlow)"),
            new Skill("data-analysis", "数据分析", "数据分析|统计分析|数据处理"),
            new Skill("excel", "办公与表格工具", "(?i)Excel|PowerBI|Power BI|PPT|Word"),
            new Skill("testing", "测试方法", "测试用例|测试方法|自动化测试|软件测试"),
            new Skill("design", "设计工具与表达", "(?i)Figma|Photoshop|Axure|交互设计|视觉设计"),
            new Skill("product", "产品与需求分析", "需求分析|产品设计|用户研究|竞品分析"),
            new Skill("hr", "人力资源业务", "招聘|人力资源|HR系统"),
            new Skill("marketing", "市场与内容策划", "市场营销|内容策划|文案|活动策划"),
            new Skill("english", "英语沟通", "英语|英文"),
            new Skill("communication", "沟通协作", "沟通|团队协作|团队合作"));
    public static List<Requirement> requirements(String original) {
        var result = new ArrayList<Requirement>();
        for (var skill : SKILLS) {
            var matcher = Pattern.compile(skill.regex()).matcher(original);
            if (!matcher.find()) continue;
            int start = matcher.start();
            int left = Math.max(original.lastIndexOf('\n', start), Math.max(original.lastIndexOf('；', start), original.lastIndexOf('。', start)));
            int right = original.indexOf('\n', start); if (right < 0) right = original.length();
            String sentence = original.substring(left + 1, Math.min(right, original.length()));
            boolean bonus = sentence.contains("优先") || sentence.contains("加分");
            result.add(new Requirement(skill.key(), skill.key(), skill.label(), bonus ? Requirement.Group.BONUS : Requirement.Group.CORE,
                    bonus ? 1 : 3, null, matcher.group(), "对照企业原文核对要求，再用项目或练习补充可验证证据。"));
        }
        return List.copyOf(result);
    }
    public static Posting posting(String source, Vacancy vacancy, Role role, String categoryId, String directionId, Instant now) {
        var requirements = requirements(vacancy.requirements());
        String skills = String.join("、", requirements.stream().map(Requirement::label).toList());
        String summary = vacancy.company() + "官方公开的" + vacancy.employmentType() + "职位，归入“" + role.label() + "”方向。";
        String jd = "公开招聘信息摘要（规则整理，非完整 JD）：\n岗位：" + vacancy.title() + "\n地点：" + String.join("、", vacancy.cities())
                + "\n要求线索：" + skills + "\n具体职责、毕业范围及投递条件请到官方原文核对；未披露截止日期。";
        var evidence = new SourceEvidence(source, now, vacancy.publishedDate(), vacancy.employmentType(), vacancy.cities(), now.plusSeconds(7 * 86400L), hash(vacancy.duties() + "\n" + vacancy.requirements()));
        return new Posting(vacancy.title(), categoryId, directionId, vacancy.company(), summary, jd, requirements,
                new Conditions(String.join("、", vacancy.cities()), "", ""), "ACTIVE", source, vacancy.url(), vacancy.id(), DEFAULT_VALID_UNTIL, evidence);
    }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
