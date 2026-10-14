package com.jobassistant.modules.jobs.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.EvidenceBatch.SkillEvidence;
import com.jobassistant.modules.jobs.domain.MatchResult.*;
import com.jobassistant.modules.jobs.domain.Requirement.Group;
import com.jobassistant.modules.profile.api.ProfileSnapshot;

/** Pure deterministic scoring over trusted normalized inputs; no AI calls or database writes. */
@Service
public class MatchingService {
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final Comparator<SkillEvidence> EVIDENCE_ORDER = Comparator
            .comparing(SkillEvidence::key).thenComparing(SkillEvidence::factId)
            .thenComparing(SkillEvidence::quote)
            .thenComparing(SkillEvidence::level, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(SkillEvidence::explicitlyAbsent);

    public MatchResult match(ProfileSnapshot profile, EvidenceBatch batch,
                             TargetRequirements target, MatchingRule rule) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(batch, "evidence batch");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(rule, "rule");
        if (!batch.profileId().equals(profile.profileId()) || !batch.profileRevision().equals(profile.revision()))
            throw new IllegalArgumentException("evidence must belong to the same profile and revision");

        Map<String, ProfileSnapshot.Fact> facts = new HashMap<>();
        for (var fact : List.copyOf(profile.facts())) {
            if (fact.factId() == null || fact.factId().isBlank() || fact.originalText() == null)
                throw new IllegalArgumentException("fact id and original text are required");
            if (facts.putIfAbsent(fact.factId(), fact) != null)
                throw new IllegalArgumentException("duplicate fact id");
        }
        Map<String, List<SkillEvidence>> valid = new HashMap<>();
        List<RejectedEvidence> rejected = new ArrayList<>();
        for (var evidence : batch.items().stream().distinct().sorted(EVIDENCE_ORDER).toList()) {
            var fact = facts.get(evidence.factId());
            Rejection problem = fact == null ? Rejection.FACT_NOT_FOUND
                    : !fact.confirmed() ? Rejection.FACT_UNCONFIRMED
                    : !fact.originalText().contains(evidence.quote()) ? Rejection.QUOTE_MISMATCH : null;
            if (problem != null) {
                rejected.add(new RejectedEvidence(evidence.key(), evidence.factId(), problem));
            } else {
                valid.computeIfAbsent(evidence.key(), ignored -> new ArrayList<>()).add(evidence);
            }
        }

        List<Item> items = normalizeRequirements(target.requirements()).stream()
                .map(requirement -> assess(requirement, valid.getOrDefault(requirement.key(), List.of())))
                .toList();
        if (items.isEmpty()) {
            return new MatchResult(profile.profileId(), profile.revision(), target.targetId(), target.revision(),
                    batch.normalizationVersion(), rule, CalculationStatus.NOT_COMPUTABLE,
                    null, null, items, rejected);
        }
        BigDecimal core = groupScore(items, Group.CORE);
        BigDecimal bonus = groupScore(items, Group.BONUS);
        BigDecimal score = core == null ? bonus.multiply(BigDecimal.valueOf(100))
                : bonus == null ? core.multiply(BigDecimal.valueOf(100))
                : core.multiply(BigDecimal.valueOf(rule.corePercent()))
                      .add(bonus.multiply(BigDecimal.valueOf(rule.bonusPercent())));
        long covered = items.stream().filter(item -> !item.evidence().isEmpty()).count();
        BigDecimal coverage = BigDecimal.valueOf(covered * 100)
                .divide(BigDecimal.valueOf(items.size()), 1, RoundingMode.HALF_UP);
        return new MatchResult(profile.profileId(), profile.revision(), target.targetId(), target.revision(),
                batch.normalizationVersion(), rule, CalculationStatus.CALCULATED,
                score.setScale(1, RoundingMode.HALF_UP), coverage, items, rejected);
    }

    private List<Requirement> normalizeRequirements(List<Requirement> requirements) {
        var ids = new HashSet<String>();
        Map<String, Requirement> merged = new TreeMap<>();
        // Stable sorting also makes descriptive field selection independent of input order.
        for (var r : requirements.stream().sorted(Comparator.comparing(Requirement::id)).toList()) {
            if (!ids.add(r.id())) throw new IllegalArgumentException("duplicate requirement id");
            merged.merge(r.key(), r, (a, b) -> {
                var primary = a.group() == Group.BONUS && b.group() == Group.CORE ? b : a;
                Integer level = a.requiredLevel();
                if (level == null) level = b.requiredLevel();
                else if (b.requiredLevel() != null) level = Math.max(level, b.requiredLevel());
                return new Requirement(primary.id(), a.key(), primary.label(), primary.group(),
                        Math.max(a.weight(), b.weight()), level,
                        primary.sourceQuote(), primary.learningAdvice());
            });
        }
        return merged.values().stream().sorted(Comparator.comparing(Requirement::group)
                .thenComparing(Requirement::key)).toList();
    }

    private Item assess(Requirement requirement, List<SkillEvidence> evidence) {
        if (evidence.isEmpty()) return item(requirement, evidence, MatchStatus.UNKNOWN, Reason.NO_EVIDENCE);
        boolean absent = evidence.stream().anyMatch(SkillEvidence::explicitlyAbsent);
        var positive = evidence.stream().filter(e -> !e.explicitlyAbsent()).toList();
        if (absent && !positive.isEmpty()) return item(requirement, evidence, MatchStatus.UNKNOWN, Reason.CONFLICT);
        if (absent) return item(requirement, evidence, MatchStatus.UNMET, Reason.EXPLICIT_ABSENCE);
        if (requirement.requiredLevel() == null)
            return item(requirement, evidence, MatchStatus.MATCHED, Reason.SUPPORTED);
        var best = positive.stream().map(SkillEvidence::level).filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        if (best.isEmpty()) return item(requirement, evidence, MatchStatus.UNKNOWN, Reason.UNKNOWN_LEVEL);
        int gap = requirement.requiredLevel() - best.get();
        return item(requirement, evidence, gap <= 0 ? MatchStatus.MATCHED
                : gap == 1 ? MatchStatus.PARTIAL : MatchStatus.UNMET,
                gap <= 0 ? Reason.SUPPORTED : Reason.LOWER_LEVEL);
    }

    private Item item(Requirement r, List<SkillEvidence> evidence, MatchStatus status, Reason reason) {
        BigDecimal credit = status == MatchStatus.MATCHED ? BigDecimal.ONE
                : status == MatchStatus.PARTIAL ? HALF : BigDecimal.ZERO;
        Action action;
        String nextStep;
        if (reason == Reason.CONFLICT) {
            action = Action.RESOLVE_CONFLICT;
            nextStep = "关于“" + r.label() + "”的事实存在冲突，请到个人经历库核对并确认后重新分析。";
        } else if (status == MatchStatus.UNKNOWN) {
            action = Action.SUPPLEMENT_FACTS;
            nextStep = reason == Reason.UNKNOWN_LEVEL
                    ? "已有“" + r.label() + "”相关证据，但程度尚不明确。请补充你独立完成的任务和实际解决的问题。"
                    : "暂未找到“" + r.label() + "”的有效证据。你是否有相关经历？如有，请补充个人职责、具体操作和真实结果；如没有，请明确说明。";
        } else if (status == MatchStatus.MATCHED) {
            action = Action.USE_EVIDENCE;
            nextStep = "该要求有事实支持，可作为定向简历的选材依据；保持原有事实，不增加未经核实的成果。";
        } else {
            action = Action.LEARN;
            nextStep = r.learningAdvice().isBlank()
                    ? "建议围绕“" + r.label() + "”开展学习和实践，完成后补充真实经历再评估。"
                    : r.learningAdvice();
        }
        return new Item(r, status, reason, credit, evidence, action, nextStep);
    }

    private BigDecimal groupScore(List<Item> items, Group group) {
        BigDecimal earned = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (var item : items) {
            if (item.requirement().group() != group) continue;
            var weight = BigDecimal.valueOf(item.requirement().weight());
            earned = earned.add(weight.multiply(item.credit()));
            total = total.add(weight);
        }
        return total.signum() == 0 ? null : earned.divide(total, PRECISION);
    }
}
