package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.Requirement;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class CatalogSeedService {
    private final CatalogService catalog; private final JobRecords records; private final JobsAccess access;
    public CatalogSeedService(CatalogService catalog, JobRecords records, JobsAccess access) { this.catalog = catalog; this.records = records; this.access = access; }
    public synchronized int seed() {
        access.admin();
        String category = "seed-mainstream-internships";
        if (records.store().find(Kind.CATEGORY, category).isEmpty()) catalog.saveCategory(category, 0, new Category("常见实习方向", ""));
        String[][] rows = {
            {"java", "Java 后端开发", "Java", "Spring Boot", "MySQL"},
            {"frontend", "前端开发", "JavaScript", "HTML/CSS", "Vue"},
            {"python", "Python 开发", "Python", "SQL", "接口开发"},
            {"testing", "软件测试", "测试用例设计", "接口测试", "缺陷跟踪"},
            {"data", "数据分析", "SQL", "Excel", "数据可视化"},
            {"product", "产品助理", "需求分析", "原型设计", "竞品分析"},
            {"operations", "用户运营", "活动策划", "用户反馈分析", "Excel"},
            {"content", "内容运营", "文案写作", "内容策划", "数据复盘"},
            {"design", "视觉设计", "版式设计", "图像处理", "作品表达"},
            {"marketing", "市场营销", "市场调研", "推广策划", "数据分析"},
            {"hr", "人力资源助理", "招聘流程", "Excel", "资料整理"},
            {"finance", "财务助理", "会计基础", "Excel", "凭证整理"}
        };
        int created = 0;
        for (var row : rows) {
            String id = "seed-" + row[0];
            if (records.store().find(Kind.PROFILE, id).isPresent()) continue;
            List<Requirement> requirements = new ArrayList<>();
            for (int i = 2; i < row.length; i++) requirements.add(new Requirement(id + "-" + i,
                    row[i].toLowerCase(Locale.ROOT).replace(' ', '_'), row[i], Requirement.Group.CORE, 1, null, "", "建议围绕" + row[i] + "完成真实练习并记录自己的职责和结果。"));
            var p = new Posting(row[1], category, "", "", "管理员维护的通用方向画像，请结合具体招聘 JD 核对。", "", requirements,
                    new Conditions("", "", ""), "DRAFT", "CURATED_STARTER", "", "", null);
            catalog.save(Kind.PROFILE, id, 0, p); created++;
        }
        return created;
    }
}
