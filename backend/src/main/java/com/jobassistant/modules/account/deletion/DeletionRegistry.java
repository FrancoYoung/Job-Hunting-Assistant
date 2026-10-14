package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.service.AccountException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.*;
import static com.jobassistant.modules.account.deletion.DeletionModels.*;

@Component
public class DeletionRegistry {
    public static final List<String> MODULES = List.of("profile","jobs","resume","aitools");
    private final Map<String,AccountDeletionParticipant> participants = new HashMap<>();
    private final Set<String> duplicates = new HashSet<>();
    private final ObjectProvider<AccountContinuationCleanup> references;
    public DeletionRegistry(List<AccountDeletionParticipant> entries, ObjectProvider<AccountContinuationCleanup> references) {
        this.references = references;
        for (var participant : entries) {
            if (MODULES.contains(participant.module()) && participants.putIfAbsent(participant.module(),participant) != null)
                duplicates.add(participant.module());
        }
    }
    public AccountDeletionParticipant participant(String module) {
        var participant = participants.get(module);
        try { return participant != null && !duplicates.contains(module) && participant.ready() ? participant : null; }
        catch (RuntimeException unavailable) { return null; }
    }
    public List<Dependency> dependencies() {
        var result = new ArrayList<Dependency>();
        for (String module : MODULES) result.add(new Dependency(module,participant(module)!=null));
        result.add(new Dependency("account",references.getIfUnique()!=null));
        return List.copyOf(result);
    }
    public boolean ready() { return dependencies().stream().allMatch(Dependency::ready); }
    public void requireReady() { if (!ready()) throw missing(); }
    public void cleanupReferences(DeletionTaskContext context) {
        var cleanup = references.getIfUnique(); if (cleanup == null) throw missing(); cleanup.cleanup(context);
    }
    public static AccountException missing() {
        return new AccountException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_NOT_READY","账号清理接口尚未接入，请稍后重试");
    }
}
