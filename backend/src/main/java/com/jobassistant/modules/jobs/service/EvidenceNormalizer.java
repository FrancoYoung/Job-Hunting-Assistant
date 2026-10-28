package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.EvidenceBatch.SkillEvidence;
import com.jobassistant.modules.jobs.integration.JobsAiClient;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class EvidenceNormalizer {
    private final JobsAiClient ai;
    private final ObjectMapper mapper;
    public EvidenceNormalizer(JobsAiClient ai, ObjectMapper mapper) { this.ai = ai; this.mapper = mapper; }
    public EvidenceBatch normalize(ProfileSnapshot profile, List<Requirement> requirements) {
        var facts = profile.facts().stream().filter(ProfileSnapshot.Fact::confirmed).toList();
        if (facts.isEmpty() || requirements.isEmpty()) return new EvidenceBatch(profile.profileId(), profile.revision(), "empty-evidence-v1", List.of());
        try {
            String json = ai.extract("""
                根据已确认事实为给定岗位要求提取能力证据，返回 {"items":[]}。
                每项字段 key(只能是给定能力键),factId,quote(事实原文完整句子，不截掉否定词),level(null或1了解/2使用过/3熟练),explicitlyAbsent(boolean)。
                只提取本人实际承担的能力，不把项目整体技术或团队成果推断成个人能力。
                使用某技术不等于优化该技术，Java 不等于 JavaScript。未明确程度使用 null。
                只有事实明确表示没有该能力时 explicitlyAbsent=true，且 level=null；不能由没提及推断不会。
                没有依据不返回该要求，不编造成果数据。
                """, Map.of("facts", facts, "requirements", requirements));
            List<SkillEvidence> evidence = mapper.readerForListOf(SkillEvidence.class).readValue(mapper.readTree(json).path("items"));
            if (evidence.size() > 500) throw JobsException.invalid("证据过多");
            var keys = requirements.stream().map(Requirement::key).collect(java.util.stream.Collectors.toSet());
            if (evidence.stream().anyMatch(e -> !keys.contains(e.key()))) throw JobsException.invalid("AI 返回未知能力键");
            return new EvidenceBatch(profile.profileId(), profile.revision(), ai.version(), evidence);
        } catch (JobsException e) { throw e; }
        catch (Exception e) { throw new JobsException(503, "JOBS_AI_INVALID_OUTPUT", "能力提取结果无法校验，请重试"); }
    }
}
