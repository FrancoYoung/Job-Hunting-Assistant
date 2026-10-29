package com.jobassistant.modules.resume.api.v1;

/** D's proposed trusted validation port, to be implemented by E through its public integration.
 * All visible fields, not only bullets, must be audited against the exact frozen basis.
 * There is deliberately no browser validation endpoint or default PASSED implementation. */
public interface GenerationFactValidator {
    boolean ready();
    CandidateEnvelope.ValidationEvidence validate(ResumeDocument document, InputBasis basis);
}
