package com.jobassistant.modules.profile.api;

import java.util.List;

/** Structured confirmed facts, including skill mastery and original evidence, for C/D/E. */
public record ConfirmedProfile(String profileId, String revision, ProfileDocument.Basics basics,
                               List<ProfileDocument.Experience> experiences, ProfileDocument.Preferences preferences,
                               ProfileCheck completeness) {
    public ConfirmedProfile { experiences = List.copyOf(experiences); }
}
