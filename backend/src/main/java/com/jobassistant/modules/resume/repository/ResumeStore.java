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
    void delete(String id, String owner, long revision);
    void deleteOwner(String owner);
    String mode();
}
