package com.jobassistant.modules.profile.api;

import java.util.List;

/** Explicit user answers only. B retains the verbatim answer and its conversation provenance. */
public final class ProfileAnswerSync {
    private ProfileAnswerSync() { }
    public record Answer(String id, String conversationId, String factId, String question, String answer) { }
    public record Result(ProfileSnapshot snapshot, ConfirmedProfile details, List<String> factIds) { }
}
