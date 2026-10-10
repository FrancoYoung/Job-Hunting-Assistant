package com.jobassistant.modules.profile.api;

/** Public cross-module contract. Owner B. */
public record ProfileSnapshot(String profileId, String revision, java.util.List<Fact> facts) {
    public record Fact(String factId, String module, String originalText, boolean confirmed) {}
}
