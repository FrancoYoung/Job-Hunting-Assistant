package com.jobassistant.modules.jobs.domain;

import java.util.Objects;

/** A normalized, independently assessable capability, not a keyword occurrence. */
public record Requirement(String id, String key, String label, Group group, int weight,
                          Integer requiredLevel, String sourceQuote, String learningAdvice) {
    public enum Group { CORE, BONUS }

    public Requirement {
        id = text(id, "requirement id");
        key = text(key, "capability key");
        label = text(label, "requirement label");
        Objects.requireNonNull(group, "group");
        if (weight < 1 || weight > 100) throw new IllegalArgumentException("weight must be 1..100");
        level(requiredLevel);
        sourceQuote = sourceQuote == null ? "" : sourceQuote.strip();
        learningAdvice = learningAdvice == null ? "" : learningAdvice.strip();
        if (id.length() > 100 || key.length() > 200 || label.length() > 200 || sourceQuote.length() > 2000 || learningAdvice.length() > 2000)
            throw new IllegalArgumentException("requirement field is too long");
    }

    static String text(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        return value.strip();
    }

    static void level(Integer value) {
        if (value != null && (value < 1 || value > 3))
            throw new IllegalArgumentException("level must be null or 1..3");
    }
}
