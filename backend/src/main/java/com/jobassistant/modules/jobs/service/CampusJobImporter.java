package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.domain.CampusCollectionModels.Marker;
import com.jobassistant.modules.jobs.integration.CampusJobsSource.Vacancy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/** Called only after admin authorization or explicit local operator bootstrap. Writes C tables only. */
@Service
public class CampusJobImporter {
    private final JobRecords records;
    private final CatalogService catalog;
    public CampusJobImporter(JobRecords records, CatalogService catalog) { this.records = records; this.catalog = catalog; }
    @Transactional
    public synchronized String upsert(String source, Vacancy vacancy) {
        var role = CampusJobNormalizer.role(vacancy.title());
        String prefix = switch (source) {
            case "TME_CAMPUS" -> "public-tme-";
            case "NETEASE_INTERNS" -> "public-netease-";
            case "LENOVO_CAMPUS" -> "public-lenovo-";
            default -> throw JobsException.invalid("不支持的来源");
        };
        String id = prefix + "job-" + vacancy.id(), markerId = "import-" + id;
        var old = records.store().find(Kind.RECRUITMENT, id);
        var markerEntry = records.store().find(Kind.IMPORT, markerId);
        // Revision markers are shared with the original operator importer. Human edits always take precedence.
        if (old.isPresent() && (markerEntry.isEmpty() || records.decode(markerEntry.get(), Marker.class).resourceRevision() != old.get().revision()
                || "ARCHIVED".equals(records.decode(old.get(), Posting.class).status()))) return "PRESERVED";
        if (role == null || CampusJobNormalizer.requirements(vacancy.requirements()).isEmpty()) {
            // A mapping rule can become more conservative. Withdraw only our untouched managed listing for review.
            if (old.isPresent() && "ACTIVE".equals(records.decode(old.get(), Posting.class).status())) {
                var saved = records.save(Kind.RECRUITMENT, id, "PUBLIC", old.get().revision(), CatalogService.withStatus(records.decode(old.get(), Posting.class), "DRAFT"), Posting.class);
                records.save(Kind.IMPORT, markerId, "PUBLIC", markerEntry.orElseThrow().revision(), new Marker(saved.revision(), "official-campus-runtime-v1"), Marker.class);
                return "UPDATED";
            }
            return "SKIPPED";
        }
        String categoryId = "public-tme-" + role.category(), directionId = "public-tme-" + role.id();
        // Reuse the existing C reference catalog. On a clean database derive a separate reference from a real source.
        if (records.store().find(Kind.PROFILE, directionId).isEmpty()) {
            categoryId = "public-campus-" + role.category(); directionId = "public-campus-" + role.id();
            ensureReference(categoryId, directionId, role, vacancy);
        }
        if (!"PUBLISHED".equals(records.get(Kind.PROFILE, directionId, Posting.class).value().status())) return "SKIPPED";
        var posting = CampusJobNormalizer.posting(source, vacancy, role, categoryId, directionId, Instant.now());
        catalog.validate(posting, Kind.RECRUITMENT);
        long revision = old.map(Entry::revision).orElse(0L);
        var saved = records.save(Kind.RECRUITMENT, id, "PUBLIC", revision, posting, Posting.class);
        records.save(Kind.IMPORT, markerId, "PUBLIC", markerEntry.map(Entry::revision).orElse(0L), new Marker(saved.revision(), "official-campus-runtime-v1"), Marker.class);
        return old.isPresent() ? "UPDATED" : "CREATED";
    }
    private void ensureReference(String categoryId, String directionId, CampusJobNormalizer.Role role, Vacancy vacancy) {
        if (records.store().find(Kind.CATEGORY, categoryId).isEmpty())
            records.save(Kind.CATEGORY, categoryId, "PUBLIC", 0, new Category(role.categoryName(), ""), Category.class);
        if (records.store().find(Kind.PROFILE, directionId).isPresent()) return;
        var profile = new Posting(role.label(), categoryId, "", "", "参考方向；具体企业要求以招聘职位为准。",
                "依据公开职位整理的参考能力，不能代替企业完整 JD。", CampusJobNormalizer.requirements(vacancy.requirements()),
                new Conditions("", "", ""), "PUBLISHED", "PUBLIC_CAMPUS_REFERENCE", "", "reference-" + role.id(), null);
        catalog.validate(profile, Kind.PROFILE);
        records.save(Kind.PROFILE, directionId, "PUBLIC", 0, profile, Posting.class);
    }
}
