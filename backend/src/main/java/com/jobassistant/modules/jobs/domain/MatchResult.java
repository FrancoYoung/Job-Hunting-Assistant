package com.jobassistant.modules.jobs.domain;

import java.math.BigDecimal;
import java.util.List;
import com.jobassistant.modules.jobs.domain.EvidenceBatch.SkillEvidence;

public record MatchResult(String profileId, String profileRevision, String targetId, String targetRevision,
                          String normalizationVersion, MatchingRule rule, CalculationStatus status,
                          BigDecimal score, BigDecimal evidenceCoverage, List<Item> items,
                          List<RejectedEvidence> rejectedEvidence) {
    public enum CalculationStatus { CALCULATED, NOT_COMPUTABLE }
    public enum MatchStatus { MATCHED, PARTIAL, UNMET, UNKNOWN }
    public enum Reason { SUPPORTED, LOWER_LEVEL, EXPLICIT_ABSENCE, NO_EVIDENCE, UNKNOWN_LEVEL, CONFLICT }
    public enum Action { USE_EVIDENCE, SUPPLEMENT_FACTS, LEARN, RESOLVE_CONFLICT }
    public enum Rejection { FACT_NOT_FOUND, FACT_UNCONFIRMED, QUOTE_MISMATCH }

    public MatchResult {
        items = List.copyOf(items);
        rejectedEvidence = List.copyOf(rejectedEvidence);
    }

    public record Item(Requirement requirement, MatchStatus status, Reason reason, BigDecimal credit,
                       List<SkillEvidence> evidence, Action action, String nextStep) {
        public Item { evidence = List.copyOf(evidence); }
    }

    public record RejectedEvidence(String key, String factId, Rejection reason) {}
}
