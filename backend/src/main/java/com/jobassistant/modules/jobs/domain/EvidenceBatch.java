package com.jobassistant.modules.jobs.domain;

import java.util.List;

/** Server-side normalization output. Never accept this as an untrusted HTTP scoring request. */
public record EvidenceBatch(String profileId, String profileRevision, String normalizationVersion,
                            List<SkillEvidence> items) {
    public EvidenceBatch {
        profileId = Requirement.text(profileId, "profile id");
        profileRevision = Requirement.text(profileRevision, "profile revision");
        normalizationVersion = Requirement.text(normalizationVersion, "normalization version");
        items = List.copyOf(items);
    }

    public record SkillEvidence(String key, String factId, String quote, Integer level,
                                boolean explicitlyAbsent) {
        public SkillEvidence {
            key = Requirement.text(key, "capability key");
            factId = Requirement.text(factId, "fact id");
            quote = Requirement.text(quote, "evidence quote");
            Requirement.level(level);
            if (explicitlyAbsent && level != null)
                throw new IllegalArgumentException("absent evidence cannot have a skill level");
        }
    }
}
