package com.jobassistant.modules.profile.api;

import java.util.List;

/** Never persists candidates; the user reviews and explicitly confirms each section. */
public record ImportPreview(ProfileDocument.Basics basics, List<ProfileDocument.Experience> experiences, List<String> warnings,
                            List<Unassigned> unassigned, String method) {
    public record Unassigned(int startLine, int endLine, String text) {}
    public ImportPreview(ProfileDocument.Basics basics, List<ProfileDocument.Experience> experiences, List<String> warnings) {
        this(basics, experiences, warnings, List.of(), "RULES");
    }
}
