package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.integration.RecruitmentSource;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service
public class RecruitmentService {
    private final RecruitmentSource source;
    private final JobRecords records;
    private final JobsAccess access;
    private final CatalogService catalog;
    public RecruitmentService(RecruitmentSource source, JobRecords records, JobsAccess access, CatalogService catalog) {
        this.source = source; this.records = records; this.access = access; this.catalog = catalog;
    }
    public List<Resource<CollectionRun>> runs() {
        access.admin();
        return records.list(Kind.COLLECTION, CollectionRun.class).stream()
                .sorted(Comparator.<Resource<CollectionRun>, Instant>comparing(Resource::updatedAt).reversed()).limit(100).toList();
    }
    public synchronized Resource<CollectionRun> collect() {
        access.admin();
        var started = Instant.now();
        boolean recent = records.list(Kind.COLLECTION, CollectionRun.class).stream()
                .anyMatch(r -> r.value().source().equals(source.name()) && r.value().startedAt().isAfter(started.minusSeconds(60)));
        if (recent) throw new JobsException(429, "JOBS_COLLECTION_RATE_LIMIT", "同一来源至少间隔一分钟再重试");
        String id = JobRecords.id();
        records.save(Kind.COLLECTION, id, "PUBLIC", 0, new CollectionRun(source.name(), "RUNNING", 0, 0, 0, "", started, null), CollectionRun.class);
        int received = 0, created = 0, skipped = 0;
        String error = "";
        try {
            var vacancies = source.fetch(); received = vacancies.size();
            for (var vacancy : vacancies) {
                try {
                    CatalogService.required(vacancy.sourceKey(), "来源标识", 500);
                    CatalogService.required(vacancy.rawJd(), "JD", 15000);
                    CatalogService.required(vacancy.sourceUrl(), "来源网址", 2000);
                    String key = UUID.nameUUIDFromBytes((source.name() + "|" + vacancy.sourceKey()).getBytes(StandardCharsets.UTF_8)).toString();
                    // Never overwrite a human-reviewed/archived listing; duplicate source records remain stable.
                    if (records.store().find(Kind.RECRUITMENT, key).isPresent()) { skipped++; continue; }
                    var posting = new Posting(vacancy.title(), "", "", vacancy.company(), "", vacancy.rawJd(), List.of(),
                            new Conditions(vacancy.city(), "", ""), "DRAFT", source.name(), vacancy.sourceUrl(), vacancy.sourceKey(), null);
                    catalog.validate(posting, Kind.RECRUITMENT);
                    records.save(Kind.RECRUITMENT, key, "PUBLIC", 0, posting, Posting.class); created++;
                } catch (JobsException e) { skipped++; error = "JOBS_SOME_ITEMS_SKIPPED"; }
            }
        } catch (JobsException e) { error = e.code(); }
        catch (RuntimeException e) { error = "JOBS_COLLECTION_FAILED"; }
        String status = error.isEmpty() ? "SUCCEEDED" : created > 0 ? "PARTIAL" : "FAILED";
        return records.save(Kind.COLLECTION, id, "PUBLIC", 1,
                new CollectionRun(source.name(), status, received, created, skipped, error, started, Instant.now()), CollectionRun.class);
    }
}
