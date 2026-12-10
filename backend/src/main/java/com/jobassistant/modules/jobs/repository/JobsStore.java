package com.jobassistant.modules.jobs.repository;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import java.util.List;
import java.util.Optional;

public interface JobsStore {
    Optional<Entry> find(Kind kind, String id);
    List<Entry> list(Kind kind);
    Entry save(Kind kind, String id, String owner, long expectedRevision, String payload);
    void delete(Kind kind, String id, long expectedRevision);
    default void deleteOwner(String owner) { }
    String mode();
}
