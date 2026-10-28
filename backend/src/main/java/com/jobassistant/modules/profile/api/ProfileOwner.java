package com.jobassistant.modules.profile.api;

/** Namespace is part of ownership. Equal USER and GUEST IDs never identify the same resource. */
public record ProfileOwner(String kind, String id) {
    public ProfileOwner {
        if ((!"USER".equals(kind) && !"GUEST".equals(kind)) || id == null || id.isBlank()) throw new IllegalArgumentException("Invalid profile owner");
    }
    public static ProfileOwner user(String id) { return new ProfileOwner("USER", id); }
    public static ProfileOwner guest(String id) { return new ProfileOwner("GUEST", id); }
}
