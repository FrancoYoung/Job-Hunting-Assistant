package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.account.api.CurrentActor;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.account.api.orchestration.TargetContinuationParticipant;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Owner C target continuation participant: validates public/owned targets and freezes user snapshots on login. */
@Component
@Profile("mysql")
public class JobsTargetContinuationParticipant implements TargetContinuationParticipant {
    private final JobRecords records;
    private final CatalogService catalog;
    private final AccountWriteGuard writes;

    public JobsTargetContinuationParticipant(JobRecords records, CatalogService catalog, AccountWriteGuard writes) {
        this.records = records;
        this.catalog = catalog;
        this.writes = writes;
    }

    @Override
    public TargetReference validateTarget(CurrentActor actor, TargetReference target) {
        if (target == null || target.targetId() == null || target.targetId().isBlank()
                || target.revision() == null || target.revision().isBlank()) {
            throw JobsException.invalid("目标岗位标识和修订不能为空");
        }
        var id = target.targetId().strip();
        var expectedRev = target.revision().strip();

        if (actor != null && "USER".equals(actor.kind()) && actor.user() != null) {
            var snap = records.store().find(Kind.SNAPSHOT, id);
            if (snap.isPresent()) {
                if (!actor.user().userId().equals(snap.get().owner())) throw JobsException.missing();
                if (!Long.toString(snap.get().revision()).equals(expectedRev)) throw JobsException.conflict();
                var value = records.decode(snap.get(), Snapshot.class);
                return new TargetReference(id, expectedRev, displayName(value.target()));
            }
        }

        for (Kind kind : List.of(Kind.RECRUITMENT, Kind.PROFILE)) {
            var entry = records.store().find(kind, id);
            if (entry.isEmpty() || !"PUBLIC".equals(entry.get().owner())) continue;
            var res = catalog.effective(records.resource(entry.get(), Posting.class));
            String status = res.value().status();
            boolean usable = kind == Kind.PROFILE ? "PUBLISHED".equals(status) : "ACTIVE".equals(status);
            if (!usable) throw JobsException.invalid("目标岗位当前已失效或需复核，请重新选择");
            if (!Long.toString(res.revision()).equals(expectedRev)) throw JobsException.conflict();
            return new TargetReference(id, expectedRev, displayName(res.value()));
        }
        throw JobsException.missing();
    }

    @Override @Transactional
    public TargetContinuationResult continueTarget(TargetContinuationContext context) {
        writes.requireActiveUserForWrite(context.targetUserId());
        var ref = context.target();
        if (ref == null || ref.targetId() == null || ref.targetId().isBlank()) {
            return new TargetContinuationResult(TargetResultState.NEEDS_TARGET_SELECTION, null, "TARGET_MISSING");
        }
        String owner = context.targetUserId();
        String id = ref.targetId().strip();

        var existingSnap = records.store().find(Kind.SNAPSHOT, id);
        if (existingSnap.isPresent() && owner.equals(existingSnap.get().owner())) {
            var value = records.decode(existingSnap.get(), Snapshot.class);
            return new TargetContinuationResult(TargetResultState.READY,
                    new TargetReference(id, Long.toString(existingSnap.get().revision()), displayName(value.target())), null);
        }

        for (Kind kind : List.of(Kind.RECRUITMENT, Kind.PROFILE)) {
            var entry = records.store().find(kind, id);
            if (entry.isEmpty() || !"PUBLIC".equals(entry.get().owner())) continue;
            var res = catalog.effective(records.resource(entry.get(), Posting.class));
            String status = res.value().status();
            boolean usable = kind == Kind.PROFILE ? "PUBLISHED".equals(status) : "ACTIVE".equals(status);
            if (!usable) {
                return new TargetContinuationResult(TargetResultState.NEEDS_TARGET_SELECTION, null, "TARGET_UNAVAILABLE");
            }
            String sourceType = kind == Kind.PROFILE ? "CATALOG" : "RECRUITMENT";
            String snapId = UUID.nameUUIDFromBytes((owner + "|" + sourceType + "|" + id + "|" + res.revision())
                    .getBytes(StandardCharsets.UTF_8)).toString();
            var saved = records.store().find(Kind.SNAPSHOT, snapId)
                    .map(e -> records.resource(e, Snapshot.class))
                    .orElseGet(() -> records.save(Kind.SNAPSHOT, snapId, owner, 0,
                            new Snapshot(sourceType, id, res.revision(), res.value()), Snapshot.class));
            return new TargetContinuationResult(TargetResultState.READY,
                    new TargetReference(saved.id(), Long.toString(saved.revision()), displayName(res.value())), null);
        }
        return new TargetContinuationResult(TargetResultState.NEEDS_TARGET_SELECTION, null, "TARGET_NOT_FOUND");
    }

    private static String displayName(Posting posting) {
        if (posting == null) return "目标岗位";
        if (posting.company() != null && !posting.company().isBlank()) {
            return posting.company() + " · " + posting.title();
        }
        return posting.title();
    }
}
