package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.aitools.api.ChangeProposal;
import com.jobassistant.modules.aitools.api.CopilotModels.Check;
import com.jobassistant.modules.aitools.api.CopilotModels.Result;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.modules.resume.api.ResumeSnapshot.Section;
import java.util.*;

/** Reads stored, unadopted suggestions against the immutable base used for their original audit. */
final class PendingCandidate {
    private PendingCandidate() { }

    static List<String> references(Section original, List<String> proposed) {
        var unique = new LinkedHashSet<>(proposed);
        return original != null && unique.equals(new HashSet<>(original.factIds())) ? original.factIds() : List.copyOf(unique);
    }

    static Result effective(ResumeSnapshot base, Result result) {
        if (result == null || !"READY".equals(result.status())) return result;
        var proposal = result.proposal();
        var candidate = proposal.candidate();
        if (candidate == null) return result;

        Map<String, Section> proposed = new LinkedHashMap<>();
        candidate.sections().forEach(section -> proposed.put(section.sectionId(), section));
        Set<String> usedFacts = new HashSet<>(), changedIds = new HashSet<>();
        List<Section> sections = new ArrayList<>();
        for (var original : base.sections()) {
            var updated = proposed.remove(original.sectionId());
            usedFacts.addAll(original.factIds());
            if (updated == null) { sections.add(original); continue; }
            var ids = references(original, updated.factIds());
            if (!updated.factIds().equals(ids)) updated = new Section(updated.sectionId(), updated.title(), updated.content(),
                ids, updated.kind(), updated.organization(), updated.startDate(), updated.endDate());
            usedFacts.addAll(ids);
            if (!original.equals(updated)) changedIds.add(updated.sectionId());
            sections.add(updated);
        }
        for (var addition : proposed.values()) {
            if (addition.factIds().size() != 1 || !usedFacts.add(addition.factIds().getFirst())) continue;
            sections.add(addition);
            changedIds.add(addition.sectionId());
        }

        List<Check> checks = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        // The generator persisted exactly one reason and one check per edit in the same order.
        for (int index = 0; index < result.checks().size(); index++) {
            var check = result.checks().get(index);
            if (!changedIds.contains(check.sectionId())) continue;
            checks.add(check);
            reasons.add(proposal.changes().get(index));
        }
        if (!changedIds.isEmpty() && sections.equals(candidate.sections()) && checks.size() == result.checks().size()) return result;

        var effective = changedIds.isEmpty() ? null : new ResumeSnapshot(candidate.resumeId(), candidate.versionId(), candidate.revision(),
            candidate.language(), candidate.targetId(), candidate.targetRevision(), candidate.profileRevision(), sections);
        var conflicts = effective == null ? List.of("建议中的段落和事实与现有简历相同，没有需要采纳的新修改。") : proposal.conflicts();
        var filtered = new ChangeProposal(proposal.taskId(), proposal.baseVersionId(), proposal.baseRevision(), effective, List.copyOf(reasons), conflicts);
        return new Result(effective == null ? "BLOCKED" : "READY", result.source(), result.requirements(), List.copyOf(checks), filtered);
    }
}
