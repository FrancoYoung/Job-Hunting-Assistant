package com.jobassistant.modules.profile.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/** Editable draft. Only explicitly confirmed sections enter ProfileSnapshot. */
public record ProfileDocument(
    String profileId, long revision, @NotNull @Valid Basics basics,
    @NotNull @Size(max = 200) List<@NotNull @Valid Experience> experiences,
    @NotNull @Valid Preferences preferences,
    @NotNull @Size(max = 100) List<String> migrationKeys
) {
    public ProfileDocument {
        if (experiences != null) experiences = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(experiences));
        if (migrationKeys != null) migrationKeys = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(migrationKeys));
    }
    public record Basics(
        @NotNull @Size(max = 100) String name,
        @NotNull @Size(max = 100) String phone,
        @NotNull @Size(max = 200) String email,
        @NotNull @Size(max = 100) String city,
        boolean confirmed
    ) {}

    public enum Module { EDUCATION, SKILL, PROJECT, INTERNSHIP, RESEARCH, COMPETITION, CAMPUS, HONOR, CERTIFICATE, LANGUAGE, SELF_EVALUATION, CUSTOM }
    public enum Mastery { MASTERED, NOT_MASTERED, UNSPECIFIED }
    public enum Origin { MANUAL, TEXT_IMPORT, PDF_IMPORT }

    public record AnswerSource(@NotBlank @Size(max = 100) String id, @NotBlank @Size(max = 100) String conversationId,
                               @NotBlank @Size(max = 500) String question, @NotBlank @Size(max = 400) String answer) { }
    public record Source(@NotNull Origin origin, @NotNull @Size(max = 10000) String excerpt, @Size(max = 100) String importId,
                         @Size(max = 50) List<@NotNull @Valid AnswerSource> answers) {
        public Source { answers = answers == null ? List.of() : List.copyOf(answers); }
        public Source(Origin origin, String excerpt) { this(origin, excerpt, null, List.of()); }
        public Source(Origin origin, String excerpt, String importId) { this(origin, excerpt, importId, List.of()); }
    }

    public record Experience(
        @NotBlank @Size(max = 100) String factId, @NotNull Module module,
        @NotNull @Size(max = 100) String customModule,
        @NotBlank @Size(max = 200) String title,
        @NotNull @Size(max = 200) String organization,
        @NotNull @Pattern(regexp = "(^$|\\d{4}-(0[1-9]|1[0-2]))") String startDate,
        @NotNull @Pattern(regexp = "(^$|\\d{4}-(0[1-9]|1[0-2]))") String endDate,
        @NotNull @Size(max = 10000) String originalText,
        boolean confirmed, @NotNull Mastery mastery, @NotNull @Valid Source source
    ) {}

    public enum JobType { INTERNSHIP, CAMPUS }
    public record Preferences(
        @NotNull @Size(max = 20) List<@NotBlank @Size(max = 100) String> directions,
        @NotNull @Size(max = 20) List<@NotBlank @Size(max = 100) String> cities,
        JobType jobType,
        @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}") String availableFrom,
        @Min(1) @Max(36) Integer internshipMonths,
        boolean confirmed
    ) {
        public Preferences {
            if (directions != null) directions = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(directions));
            if (cities != null) cities = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(cities));
        }
    }

    public static ProfileDocument empty() {
        return new ProfileDocument(java.util.UUID.randomUUID().toString(), 0,
            new Basics("", "", "", "", false), List.of(),
            new Preferences(List.of(), List.of(), null, null, null, false), List.of());
    }
}
