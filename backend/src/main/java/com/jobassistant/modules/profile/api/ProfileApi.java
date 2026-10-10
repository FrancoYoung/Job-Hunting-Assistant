package com.jobassistant.modules.profile.api;

/** Owner B. Consumers depend on this interface, never internal services. */
public interface ProfileApi {
    ProfileSnapshot getConfirmedSnapshot(String userId);
}
