package com.jobassistant.modules.resume.api.v1;

import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.jobs.api.JobTarget;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** Complete copies of currently published B/C snapshot fields, not pointers to their latest state. */
public record InputBasis(Profile profile, Target target) {
    public InputBasis { required(profile, "profile"); required(target, "target"); }

    public record Profile(String profileId, String revision, List<Fact> facts) {
        public Profile {
            profileId = id(profileId, "profileId"); revision = id(revision, "profile revision");
            facts = list(facts, "facts", 1, 1000); unique(facts, Fact::factId, "facts");
        }
    }
    public record Fact(String factId, String module, String originalText, boolean confirmed) {
        public Fact {
            factId = id(factId, "factId"); module = text(module, "fact module", 80);
            originalText = text(originalText, "originalText", 12000);
            if (!confirmed) throw new IllegalArgumentException("Input basis accepts confirmed facts only");
        }
    }
    public record Target(String targetId, String revision, String title, String sourceType,
            List<String> coreRequirements, List<String> bonusRequirements) {
        public Target {
            targetId = id(targetId, "targetId"); revision = id(revision, "target revision");
            title = text(title, "target title", 160);
            if (sourceType == null || !Set.of("JD", "CATALOG", "RECRUITMENT").contains(sourceType)) {
                throw new IllegalArgumentException("Unsupported target sourceType");
            }
            coreRequirements = list(coreRequirements, "coreRequirements", 1, 100);
            bonusRequirements = list(bonusRequirements, "bonusRequirements", 0, 100);
            coreRequirements.forEach(v -> text(v, "core requirement", 1200));
            bonusRequirements.forEach(v -> text(v, "bonus requirement", 1200));
        }
    }

    /** Call only after B/C have authorized the caller; copying data is not permission checking. */
    public static InputBasis copyOf(ProfileSnapshot profile, JobTarget target) {
        required(profile, "profile"); required(target, "target");
        if (profile.facts() == null) throw new IllegalArgumentException("facts are required");
        return new InputBasis(new Profile(profile.profileId(), profile.revision(), profile.facts().stream()
            .map(f -> new Fact(f.factId(), f.module(), f.originalText(), f.confirmed())).toList()),
            new Target(target.targetId(), target.revision(), target.title(), target.sourceType(),
                target.coreRequirements(), target.bonusRequirements()));
    }

    public void validateReferences(ResumeDocument document) {
        required(document, "document");
        var ids = profile.facts().stream().map(Fact::factId).collect(Collectors.toSet());
        for (var section : document.sections()) for (var entry : section.entries()) for (var bullet : entry.bullets()) {
            if (!ids.containsAll(bullet.factIds())) throw new IllegalArgumentException("Unknown fact reference in document");
        }
    }
}
