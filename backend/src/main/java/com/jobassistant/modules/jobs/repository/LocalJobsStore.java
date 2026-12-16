package com.jobassistant.modules.jobs.repository;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.service.JobsException;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/** Local development only. Deliberately volatile and reported as such by /status. */
@Repository
@Profile("!mysql")
public class LocalJobsStore implements JobsStore {
    private final Map<Kind, Map<String, Entry>> records = new EnumMap<>(Kind.class);
    public synchronized Optional<Entry> find(Kind kind, String id) { return Optional.ofNullable(bucket(kind).get(id)); }
    public synchronized List<Entry> list(Kind kind) { return List.copyOf(bucket(kind).values()); }
    public synchronized Entry save(Kind kind, String id, String owner, long expectedRevision, String payload) {
        var old = bucket(kind).get(id);
        if (expectedRevision < 0 || (old == null ? expectedRevision != 0 : old.revision() != expectedRevision))
            throw JobsException.conflict();
        if (old != null && !old.owner().equals(owner)) throw JobsException.missing();
        var value = new Entry(id, owner, expectedRevision + 1, payload, Instant.now());
        bucket(kind).put(id, value);
        return value;
    }
    public synchronized void delete(Kind kind, String id, long expectedRevision) {
        var old = bucket(kind).get(id);
        if (old == null) throw JobsException.missing();
        if (old.revision() != expectedRevision) throw JobsException.conflict();
        bucket(kind).remove(id);
    }
    public synchronized void deleteOwner(String owner) {
        for (Kind kind : List.of(Kind.JD, Kind.SNAPSHOT, Kind.MATCH)) {
            bucket(kind).values().removeIf(entry -> owner.equals(entry.owner()));
        }
    }
    public String mode() { return "LOCAL_VOLATILE"; }
    private Map<String, Entry> bucket(Kind kind) { return records.computeIfAbsent(kind, ignored -> new LinkedHashMap<>()); }
}
