package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.api.ProfileTransferApi;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuestMigrationService implements ProfileTransferApi {
    private final ProfileService profiles;
    private final ProfileRepository repository;
    public GuestMigrationService(ProfileService profiles, ProfileRepository repository) {
        this.profiles = profiles; this.repository = repository;
    }

    @Override
    public MigrationPreview preview(ProfileDocument guest) {
        profiles.validate(guest);
        var account = profiles.read();
        return new MigrationPreview(account, guest, account.revision() > 0);
    }

    @Override
    @Transactional
    public ProfileDocument migrate(MigrationRequest request) {
        if (request == null || request.idempotencyKey() == null || request.idempotencyKey().isBlank()
            || request.idempotencyKey().length() > 100 || request.strategy() == null)
            throw new ProfileException(org.springframework.http.HttpStatus.BAD_REQUEST, "PROFILE_INVALID", "迁移请求无效。");
        profiles.validate(request.draft());
        String owner = profiles.requireWritableOwner();
        var current = repository.find(owner).orElseGet(ProfileDocument::empty);
        if (current.migrationKeys().contains(request.idempotencyKey())) return current;
        if (current.revision() != request.expectedRevision()) throw ProfileException.conflict();
        if (current.migrationKeys().size() >= 100)
            throw new ProfileException(org.springframework.http.HttpStatus.CONFLICT, "PROFILE_MIGRATION_LIMIT", "迁移记录达到上限，请联系维护人员。");
        var draft = request.draft();
        boolean replace = current.revision() == 0 || request.strategy() == Strategy.REPLACE;
        var entries = replace ? List.copyOf(draft.experiences()) : merge(current.experiences(), draft.experiences());
        var keys = new ArrayList<>(current.migrationKeys());
        keys.add(request.idempotencyKey());
        var saved = new ProfileDocument(current.profileId(), current.revision() + 1,
            replace ? draft.basics() : current.basics(), entries,
            replace ? draft.preferences() : current.preferences(), List.copyOf(keys));
        profiles.validate(saved);
        return repository.save(owner, current.revision(), saved);
    }

    private List<ProfileDocument.Experience> merge(List<ProfileDocument.Experience> existing, List<ProfileDocument.Experience> incoming) {
        var result = new ArrayList<>(existing);
        var ids = new HashSet<String>();
        existing.forEach(e -> ids.add(e.factId()));
        for (var entry : incoming) {
            // Content equality makes retries with a regenerated browser key safe for entries too.
            if (result.stream().anyMatch(e -> sameContent(e, entry))) continue;
            String id = ids.contains(entry.factId()) ? UUID.randomUUID().toString() : entry.factId();
            ids.add(id);
            result.add(new ProfileDocument.Experience(id, entry.module(), entry.customModule(), entry.title(), entry.organization(),
                entry.startDate(), entry.endDate(), entry.originalText(), entry.confirmed(), entry.mastery(), entry.source()));
        }
        return List.copyOf(result);
    }
    private boolean sameContent(ProfileDocument.Experience a, ProfileDocument.Experience b) {
        return a.module() == b.module() && a.customModule().equals(b.customModule()) && a.title().equals(b.title())
            && a.organization().equals(b.organization()) && a.startDate().equals(b.startDate()) && a.endDate().equals(b.endDate())
            && a.originalText().equals(b.originalText()) && a.mastery() == b.mastery() && a.confirmed() == b.confirmed();
    }
}
