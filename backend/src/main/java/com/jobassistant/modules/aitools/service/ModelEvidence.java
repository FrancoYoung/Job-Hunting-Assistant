package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.resume.api.ResumeSnapshot;

import java.util.*;

/** A bounded view for the provider. The full snapshot stays available for revision and quote checks. */
final class ModelEvidence {
    private static final int TEXT_BUDGET = 24_000;
    private static final int MAX_EXCERPT = 4_000;
    private static final int EXTRA_FACTS = 40;

    private ModelEvidence() { }

    static List<ProfileSnapshot.Fact> select(ProfileSnapshot profile, List<ResumeSnapshot.Section> sections,
                                             String discussion, boolean includeOtherFacts) {
        var references = new HashSet<String>();
        sections.forEach(s -> references.addAll(s.factIds()));
        var preferred = new ArrayList<ProfileSnapshot.Fact>();
        var others = new ArrayList<ProfileSnapshot.Fact>();
        for (var fact : profile.confirmedExperienceFacts()) {
            String title = fact.originalText().lines().findFirst().orElse("").strip();
            boolean named = includeOtherFacts && title.length() >= 2 && discussion.contains(title);
            if (references.contains(fact.factId()) || named) preferred.add(fact);
            else if (includeOtherFacts && others.size() < EXTRA_FACTS) others.add(fact);
        }
        // A referenced fact always gets room, even if an earlier fact fills its entire excerpt.
        var result = new ArrayList<ProfileSnapshot.Fact>();
        int remaining = append(preferred, result, TEXT_BUDGET, includeOtherFacts ? MAX_EXCERPT : TEXT_BUDGET);
        append(others, result, remaining, MAX_EXCERPT);
        return List.copyOf(result);
    }

    private static int append(List<ProfileSnapshot.Fact> facts, List<ProfileSnapshot.Fact> out, int remaining, int excerptLimit) {
        for (int i = 0; i < facts.size() && remaining > 0; i++) {
            var fact = facts.get(i);
            int cap = Math.min(excerptLimit, remaining / (facts.size() - i));
            if (cap <= 0) break;
            String text = fact.originalText();
            if (text.length() > cap) {
                // Preserve the experience title and the end where results and mastery qualifiers often live.
                int head = cap * 2 / 3;
                text = cap < 4 ? text.substring(0, cap) : text.substring(0, head) + "…" + text.substring(text.length() - (cap - head - 1));
            }
            out.add(new ProfileSnapshot.Fact(fact.factId(), fact.module(), text, true));
            remaining -= text.length();
        }
        return remaining;
    }
}
