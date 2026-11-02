package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.aitools.api.AiToolsApi;
import org.springframework.stereotype.Service;
import java.util.*;

/** Separate from ResumeService to avoid D/E constructor cycles. */
@Service
public class ResumeVersionService {
    private final ResumeService resumes;
    private final AiToolsApi ai;
    private final ProfileApi profiles;
    public ResumeVersionService(ResumeService resumes, AiToolsApi ai, ProfileApi profiles) { this.resumes = resumes; this.ai = ai; this.profiles = profiles; }
    public View confirm(String id, Confirm input) {
        if (input == null || input.selectedSectionIds() == null || input.selectedSectionIds().isEmpty() || input.selectedSectionIds().size() > 20
                || input.selectedSectionIds().stream().anyMatch(Objects::isNull) || new HashSet<>(input.selectedSectionIds()).size() != input.selectedSectionIds().size()) throw ResumeException.invalid("请选择需要采纳的修改。");
        ResumeRules.text(input.taskId(), 100, true);
        input.selectedSectionIds().forEach(s -> ResumeRules.text(s, 100, true));
        String fingerprint = input.selectedSectionIds().stream().sorted().map(s -> s.length() + ":" + s).collect(java.util.stream.Collectors.joining());
        var done = resumes.confirmed(id, input.taskId(), fingerprint); if (done.isPresent()) return done.get();
        var view = resumes.get(id); if (view.revision() != input.baseRevision()) throw ResumeException.conflict();
        var base = resumes.getSnapshot(id, view.currentVersionId()); var proposal = ai.getProposal(input.taskId());
        if (proposal == null || proposal.candidate() == null || !proposal.conflicts().isEmpty() || !input.taskId().equals(proposal.taskId())) throw ResumeException.invalid("候选未通过校验或已失效。");
        var candidate = proposal.candidate(); ResumeRules.snapshot(candidate);
        if (!id.equals(candidate.resumeId()) || !base.versionId().equals(proposal.baseVersionId()) || !base.revision().equals(proposal.baseRevision()) || !base.versionId().equals(candidate.versionId()) || !base.revision().equals(candidate.revision()) || !base.profileRevision().equals(candidate.profileRevision())) throw ResumeException.conflict();
        var old = new LinkedHashMap<String, ResumeSnapshot.Section>(); base.sections().forEach(s -> old.put(s.sectionId(), s));
        var changed = new LinkedHashMap<String, ResumeSnapshot.Section>(); candidate.sections().stream().filter(s -> !s.equals(old.get(s.sectionId()))).forEach(s -> changed.put(s.sectionId(), s));
        if (!changed.keySet().containsAll(input.selectedSectionIds())) throw ResumeException.invalid("所选修改不属于当前候选。");
        var selected = new HashSet<>(input.selectedSectionIds()); var sections = new ArrayList<ResumeSnapshot.Section>();
        for (var s : base.sections()) sections.add(selected.contains(s.sectionId()) ? changed.get(s.sectionId()) : s);
        candidate.sections().stream().filter(s -> !old.containsKey(s.sectionId()) && selected.contains(s.sectionId())).forEach(sections::add);
        var composed = new ResumeSnapshot(id, base.versionId(), base.revision(), base.language(), base.targetId(), base.targetRevision(), base.profileRevision(), List.copyOf(sections)); ResumeRules.snapshot(composed);
        var facts = profiles.getConfirmedSnapshot(resumes.owner()); if (!facts.revision().equals(base.profileRevision())) throw ResumeException.conflict();
        var checks = ai.validateFacts(facts, composed.sections().stream().filter(s -> selected.contains(s.sectionId())).toList());
        if (checks == null || checks.size() != selected.size() || !checks.stream().map(c -> c.sectionId()).collect(java.util.stream.Collectors.toSet()).equals(selected)
                || checks.stream().anyMatch(c -> !"SUPPORTED".equals(c.status()))) throw new ResumeException(422, "RESUME_FACT_CHECK_FAILED", "所选内容未通过事实校验，原简历已保留。");
        return resumes.publishCandidate(id, input.baseRevision(), input.taskId(), fingerprint, composed);
    }
}
