package com.jobassistant.modules.jobs.api;

/** Public cross-module contract. Owner C. */
public record JobTarget(String targetId, String revision, String title, String sourceType, java.util.List<String> coreRequirements, java.util.List<String> bonusRequirements) {

}
