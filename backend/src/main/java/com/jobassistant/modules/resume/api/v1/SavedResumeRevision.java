package com.jobassistant.modules.resume.api.v1;

import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** Stored-content draft. A record instance alone is not proof that a database save occurred. */
public record SavedResumeRevision(String ownerUserId, String resumeId, String versionId,
        String revision, ResumeDocument document, InputBasis basis) {
    public SavedResumeRevision {
        ownerUserId = id(ownerUserId, "ownerUserId"); resumeId = id(resumeId, "resumeId");
        versionId = id(versionId, "versionId"); revision = id(revision, "revision");
        required(document, "document");
        if (basis != null) {
            basis.validateReferences(document);
        } else if (document.sections().stream().flatMap(s -> s.entries().stream()).flatMap(e -> e.bullets().stream())
                .anyMatch(b -> b.verification() != ResumeDocument.Verification.MANUAL_UNVERIFIED || !b.factIds().isEmpty())) {
            throw new IllegalArgumentException("A manual resume without input basis must contain only unverified text without fact references");
        }
    }
}
