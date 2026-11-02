package com.jobassistant.modules.resume.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import java.util.*;

/** Initial assembly uses confirmed source text verbatim. AI rewrites remain E candidates. */
@Service
public class ResumeGenerationService {
    public List<ResumeSnapshot.Section> assemble(ConfirmedProfile facts, List<String> selected) {
        var available = new HashMap<String, ProfileDocument.Experience>(); facts.experiences().forEach(f -> available.put(f.factId(), f));
        return selected.stream().map(factId -> {
            var f = available.get(factId);
            if (f == null || !f.confirmed() || (f.module() == ProfileDocument.Module.SKILL && f.mastery() == ProfileDocument.Mastery.NOT_MASTERED)) throw ResumeException.invalid("所选经历未确认或技能明确未掌握。");
            if (f.originalText().isBlank()) throw ResumeException.invalid("所选经历缺少正文，请先补充经历库。");
            return new ResumeSnapshot.Section(UUID.randomUUID().toString(), f.title(), f.originalText(), List.of(f.factId()), f.module().name(), f.organization(), f.startDate(), f.endDate());
        }).toList();
    }
}
