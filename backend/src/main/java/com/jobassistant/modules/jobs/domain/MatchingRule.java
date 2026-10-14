package com.jobassistant.modules.jobs.domain;

public record MatchingRule(String version, int corePercent, int bonusPercent) {
    public static final MatchingRule DRAFT_V1 = new MatchingRule("jobs-match-v1-draft", 80, 20);

    public MatchingRule {
        version = Requirement.text(version, "rule version");
        if (corePercent < 1 || bonusPercent < 1 || corePercent + bonusPercent != 100)
            throw new IllegalArgumentException("group percentages must be positive and sum to 100");
    }
}
