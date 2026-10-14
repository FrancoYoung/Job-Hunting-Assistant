package com.jobassistant.modules.jobs.domain;

import java.util.List;

public record TargetRequirements(String targetId, String revision, List<Requirement> requirements) {
    public TargetRequirements {
        targetId = Requirement.text(targetId, "target id");
        revision = Requirement.text(revision, "target revision");
        requirements = List.copyOf(requirements);
    }
}
