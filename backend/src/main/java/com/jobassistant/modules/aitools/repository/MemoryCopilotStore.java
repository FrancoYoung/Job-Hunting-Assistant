package com.jobassistant.modules.aitools.repository;

import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/** Local/account-test mode only. Store serialized copies to match JDBC's detached semantics. */
@Repository
@Profile("!mysql")
public class MemoryCopilotStore implements CopilotStore {
    private final Map<String, Entry> rows = new LinkedHashMap<>();
    public synchronized Optional<Entry> find(Kind kind, String owner, String id) {
        return Optional.ofNullable(rows.get(id)).filter(e -> e.kind() == kind && e.owner().equals(owner));
    }
    public synchronized List<Entry> list(Kind kind, String owner, String parentId) {
        return rows.values().stream().filter(e -> e.kind() == kind && e.owner().equals(owner)
            && (parentId == null || parentId.equals(e.parentId())))
            .sorted(Comparator.comparing(Entry::createdAt).reversed().thenComparing(Entry::id)).toList();
    }
    public synchronized Optional<Entry> task(String owner, String taskId) {
        return rows.values().stream().filter(e -> e.kind() == Kind.CONVERSATION && e.owner().equals(owner) && taskId.equals(e.taskId())).findFirst();
    }
    public synchronized Entry save(Entry e) {
        var old = rows.get(e.id());
        if (e.revision() == 0 ? old != null : old == null || old.revision() != e.revision() || !old.owner().equals(e.owner())) throw CopilotStore.conflict();
        if (e.kind() == Kind.SCORE && (find(Kind.CONVERSATION, e.owner(), e.parentId()).isEmpty()
            || rows.values().stream().anyMatch(r -> !r.id().equals(e.id()) && r.owner().equals(e.owner()) && Objects.equals(r.parentId(), e.parentId()) && Objects.equals(r.requestId(), e.requestId())))) throw CopilotStore.conflict();
        var saved = new Entry(e.kind(), e.id(), e.owner(), e.parentId(), e.taskId(), e.requestId(), e.revision() + 1, e.payload(), e.createdAt(), e.expiresAt());
        rows.put(e.id(), saved); return saved;
    }
    public synchronized void deleteConversation(String owner, String id, long revision) {
        var old = find(Kind.CONVERSATION, owner, id).orElseThrow(CopilotStore::conflict);
        if (old.revision() != revision) throw CopilotStore.conflict();
        rows.values().removeIf(e -> e.owner().equals(owner) && (e.id().equals(id) || id.equals(e.parentId())));
    }
    public synchronized void deleteOwner(String owner) {
        rows.values().removeIf(e -> owner.equals(e.owner()));
    }
    public synchronized void purgeExpired(String owner, Instant now) {
        Set<String> expired = new HashSet<>();
        rows.values().stream().filter(e -> e.owner().equals(owner) && !e.expiresAt().isAfter(now)).forEach(e -> expired.add(e.id()));
        rows.values().removeIf(e -> e.owner().equals(owner) && (expired.contains(e.id()) || expired.contains(e.parentId())));
    }
    public boolean persistent() { return false; }
}
