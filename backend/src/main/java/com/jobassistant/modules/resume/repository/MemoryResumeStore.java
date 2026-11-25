package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.service.ResumeException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.*;

@Repository
@Profile("!mysql")
public class MemoryResumeStore implements ResumeStore {
    private record Lease(String token, Instant expiresAt) { }
    private final Map<String, Map<String, Lease>> confirmations = new HashMap<>();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    public synchronized Optional<Entry> find(String id, String owner) { return Optional.ofNullable(entries.get(id)).filter(e -> e.owner().equals(owner)); }
    public synchronized List<Entry> list(String owner) { return entries.values().stream().filter(e -> e.owner().equals(owner)).toList(); }
    public synchronized Entry save(String id, String owner, long expected, String payload) {
        var old = entries.get(id);
        if (old != null && !old.owner().equals(owner)) throw ResumeException.missing();
        if (expected < 0 || (old == null ? expected != 0 : old.revision() != expected)) throw ResumeException.conflict();
        var entry = new Entry(id, owner, expected + 1, payload, Instant.now()); entries.put(id, entry); return entry;
    }
    public synchronized boolean reserveConfirmation(String id, String taskId, String token, Instant now, Instant expiresAt) {
        if (!entries.containsKey(id)) throw ResumeException.missing();
        var leases = confirmations.computeIfAbsent(id, ignored -> new HashMap<>());
        var old = leases.get(taskId);
        if (old != null && old.expiresAt().isAfter(now)) return false;
        leases.put(taskId, new Lease(token, expiresAt));
        return true;
    }
    public synchronized void releaseConfirmation(String id, String taskId, String token) {
        var leases = confirmations.get(id);
        if (leases == null) return;
        var current = leases.get(taskId);
        if (current != null && current.token().equals(token)) leases.remove(taskId);
        if (leases.isEmpty()) confirmations.remove(id);
    }
    public synchronized Entry saveConfirmed(String id, String owner, long revision, String payload, String taskId, String token, Instant now) {
        var lease = confirmations.getOrDefault(id, Map.of()).get(taskId);
        if (lease == null || !lease.token().equals(token) || !lease.expiresAt().isAfter(now)) throw ResumeException.confirming();
        var entry = save(id, owner, revision, payload);
        releaseConfirmation(id, taskId, token);
        return entry;
    }
    public synchronized void delete(String id, String owner, long revision) {
        var old = find(id, owner).orElseThrow(ResumeException::missing);
        if (old.revision() != revision) throw ResumeException.conflict(); entries.remove(id); confirmations.remove(id);
    }
    public synchronized void deleteOwner(String owner) {
        for (var entry : list(owner)) delete(entry.id(), owner, entry.revision());
    }
    public String mode() { return "LOCAL_VOLATILE"; }
}
