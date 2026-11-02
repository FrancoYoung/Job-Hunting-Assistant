package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.service.ResumeException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.*;

@Repository
@Profile("!mysql")
public class MemoryResumeStore implements ResumeStore {
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    public synchronized Optional<Entry> find(String id, String owner) { return Optional.ofNullable(entries.get(id)).filter(e -> e.owner().equals(owner)); }
    public synchronized List<Entry> list(String owner) { return entries.values().stream().filter(e -> e.owner().equals(owner)).toList(); }
    public synchronized Entry save(String id, String owner, long expected, String payload) {
        var old = entries.get(id);
        if (old != null && !old.owner().equals(owner)) throw ResumeException.missing();
        if (expected < 0 || (old == null ? expected != 0 : old.revision() != expected)) throw ResumeException.conflict();
        var entry = new Entry(id, owner, expected + 1, payload, Instant.now()); entries.put(id, entry); return entry;
    }
    public synchronized void delete(String id, String owner, long revision) {
        var old = find(id, owner).orElseThrow(ResumeException::missing);
        if (old.revision() != revision) throw ResumeException.conflict(); entries.remove(id);
    }
    public synchronized void deleteOwner(String owner) { entries.values().removeIf(e -> e.owner().equals(owner)); }
    public String mode() { return "LOCAL_VOLATILE"; }
}
