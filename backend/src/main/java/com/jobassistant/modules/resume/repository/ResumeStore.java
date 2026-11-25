package com.jobassistant.modules.resume.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Whole aggregate CAS: versions, current pointer and confirmation receipts publish together. */
public interface ResumeStore {
    record Entry(String id, String owner, long revision, String payload, Instant updatedAt) { }
    Optional<Entry> find(String id, String owner);
    List<Entry> list(String owner);
    Entry save(String id, String owner, long expectedRevision, String payload);
    boolean reserveConfirmation(String id, String taskId, String token, Instant now, Instant expiresAt);
    void releaseConfirmation(String id, String taskId, String token);
    Entry saveConfirmed(String id, String owner, long expectedRevision, String payload, String taskId, String token, Instant now);
    void delete(String id, String owner, long revision);
    void deleteOwner(String owner);
    String mode();
}
