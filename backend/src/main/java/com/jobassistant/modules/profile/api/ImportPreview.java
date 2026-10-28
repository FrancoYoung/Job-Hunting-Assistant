package com.jobassistant.modules.profile.api;

import java.util.List;

/** Never persists candidates; the user reviews and explicitly confirms each section. */
public record ImportPreview(ProfileDocument.Basics basics, List<ProfileDocument.Experience> experiences, List<String> warnings) {}
