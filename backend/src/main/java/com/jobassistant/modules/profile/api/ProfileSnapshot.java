package com.jobassistant.modules.profile.api;

import java.util.List;
import java.util.Set;

/** Public cross-module contract. Owner B. */
public record ProfileSnapshot(String profileId, String revision, List<Fact> facts) {
    /** Basic contact fields belong to the profile. Resume prose uses experience evidence. */
    public List<Fact> confirmedExperienceFacts() {
        var contactIds = Set.of(profileId + ":name", profileId + ":phone", profileId + ":email", profileId + ":city");
        return facts.stream().filter(Fact::confirmed)
            .filter(fact -> !("BASIC".equals(fact.module()) && contactIds.contains(fact.factId())))
            .toList();
    }

    public record Fact(String factId, String module, String originalText, boolean confirmed) {}
}
