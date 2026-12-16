package com.jobassistant.modules.jobs.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.jobs.api.JobTarget;
import com.jobassistant.modules.jobs.api.JobTargetDetails;
import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.shared.error.ModuleApiException;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.util.*;

@Service
public class JobsService implements JobsApi {
    private final JobRecords records;
    private final JobsAccess access;
    private final CatalogService catalog;
    private final JdParserService jd;
    private final ProfileApi profiles;
    private final EvidenceNormalizer normalizer;
    private final MatchingService matching;
    public JobsService(JobRecords records, JobsAccess access, CatalogService catalog, JdParserService jd,
                       ProfileApi profiles, EvidenceNormalizer normalizer, MatchingService matching) {
        this.records = records; this.access = access; this.catalog = catalog; this.jd = jd;
        this.profiles = profiles; this.normalizer = normalizer; this.matching = matching;
    }
    @Override
    public JobTarget getTarget(String targetId) {
        var snapshot = snapshot(targetId); var target = snapshot.value().target();
        return new JobTarget(snapshot.id(), Long.toString(snapshot.revision()), target.title(), snapshot.value().sourceType(),
                target.requirements().stream().filter(r -> r.group() == Requirement.Group.CORE).map(Requirement::label).toList(),
                target.requirements().stream().filter(r -> r.group() == Requirement.Group.BONUS).map(Requirement::label).toList());
    }
    @Override
    public JobTargetDetails getTargetDetails(String targetId) {
        var value = snapshot(targetId).value().target();
        return new JobTargetDetails(getTarget(targetId), value.company(), value.responsibilities(),
                value.rawJd(), value.sourceUrl(), value.sourceEvidence() == null ? null : value.sourceEvidence().retrievedAt());
    }
    public Resource<Snapshot> select(String sourceType, String sourceId, long revision) {
        String owner = access.owner();
        CatalogService.required(sourceType, "来源类型", 24); CatalogService.required(sourceId, "来源编号", 100);
        Posting target;
        long actual;
        if ("JD".equals(sourceType)) {
            var value = jd.get(sourceId);
            if (!"CONFIRMED".equals(value.value().status())) throw JobsException.invalid("请先确认 JD 解析结果");
            target = value.value().candidate(); actual = value.revision();
        } else {
            Kind kind = switch (sourceType) { case "CATALOG" -> Kind.PROFILE; case "RECRUITMENT" -> Kind.RECRUITMENT; default -> throw JobsException.invalid("目标来源不合法"); };
            var value = catalog.publicOne(kind, sourceId); target = value.value(); actual = value.revision();
            if ("EXPIRED".equals(target.status())) throw JobsException.invalid("该招聘职位已过期，请选择有效职位");
            if ("RECHECK".equals(target.status())) throw JobsException.invalid("该职位资料已超过复核周期，请更新官方来源核验后再选择；这不代表企业已停止招聘");
        }
        if (revision != actual) throw JobsException.conflict();
        String id = UUID.nameUUIDFromBytes((owner + "|" + sourceType + "|" + sourceId + "|" + revision).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        var old = records.store().find(Kind.SNAPSHOT, id);
        if (old.isPresent()) { access.own(old.get()); return records.resource(old.get(), Snapshot.class); }
        try { return records.save(Kind.SNAPSHOT, id, owner, 0, new Snapshot(sourceType, sourceId, revision, target), Snapshot.class); }
        catch (JobsException e) { if (e.status() == 409) return snapshot(id); throw e; }
    }
    public Resource<Snapshot> snapshot(String id) { var entry = records.entry(Kind.SNAPSHOT, id); access.own(entry); return records.resource(entry, Snapshot.class); }
    public List<Resource<Snapshot>> listSnapshots() {
        String owner = access.owner();
        return records.store().list(Kind.SNAPSHOT).stream()
                .filter(entry -> owner.equals(entry.owner()))
                .map(entry -> records.resource(entry, Snapshot.class))
                .sorted(Comparator.<Resource<Snapshot>, java.time.Instant>comparing(Resource::updatedAt).reversed().thenComparing(Resource::id))
                .limit(50).toList();
    }
    public List<Resource<JdDraft>> listJdAnalyses() {
        String owner = access.owner();
        return records.store().list(Kind.JD).stream()
                .filter(entry -> owner.equals(entry.owner()))
                .map(entry -> records.resource(entry, JdDraft.class))
                .sorted(Comparator.<Resource<JdDraft>, java.time.Instant>comparing(Resource::updatedAt).reversed().thenComparing(Resource::id))
                .limit(50).toList();
    }
    public record MaterialRequirement(String label, Requirement.Group group, int weight, List<String> factIds) {}
    public record MaterialEvidence(String targetId, String targetRevision, String profileRevision,
                                   List<MaterialRequirement> requirements) {}

    /** Same local evidence as recommendations. Never call AI or overwrite a saved analysis on page load. */
    public MaterialEvidence materialEvidence(String id, String expectedProfileRevision) {
        var target = snapshot(id);
        String owner = access.owner();
        var profile = profiles.getConfirmedSnapshot(owner);
        if (!profile.revision().equals(expectedProfileRevision)) throw JobsException.conflict();
        var details = profiles.getConfirmedDetails(owner);
        if (!profile.profileId().equals(details.profileId()) || !profile.revision().equals(details.revision()))
            throw JobsException.conflict();
        var requirements = target.value().target().requirements();
        var batch = new RecommendationEvidence(profile, details).forRequirements(requirements);
        String revision = Long.toString(target.revision());
        var match = matching.match(profile, batch, new TargetRequirements(id, revision, requirements), MatchingRule.DRAFT_V1);
        var materials = match.items().stream().map(item -> {
            var requirement = item.requirement();
            var facts = switch (item.status()) {
                case MATCHED, PARTIAL -> item.evidence().stream().filter(e -> !e.explicitlyAbsent())
                        .map(EvidenceBatch.SkillEvidence::factId).distinct().toList();
                default -> List.<String>of();
            };
            return new MaterialRequirement(requirement.label(), requirement.group(), requirement.weight(), facts);
        }).toList();
        return new MaterialEvidence(id, revision, profile.revision(), materials);
    }

    public Resource<Assessment> match(String id, String expectedRevision) {
        String owner = access.owner(); var snapshot = snapshot(id);
        var profile = profiles.getConfirmedSnapshot(owner);
        if (expectedRevision == null || !expectedRevision.equals(profile.revision())) throw JobsException.conflict();
        var target = new TargetRequirements(id, Long.toString(snapshot.revision()), snapshot.value().target().requirements());
        var evidence = normalizer.normalize(profile, target.requirements());
        var result = matching.match(profile, evidence, target, MatchingRule.DRAFT_V1);
        // Recheck the facts after the potentially slow upstream call.
        if (!profile.revision().equals(profiles.getConfirmedSnapshot(owner).revision())) throw JobsException.conflict();
        String key = UUID.nameUUIDFromBytes((owner + "|" + snapshot.value().sourceType() + "|" + snapshot.value().sourceId()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        var old = records.store().find(Kind.MATCH, key);
        return records.save(Kind.MATCH, key, owner, old.map(Entry::revision).orElse(0L),
                new Assessment(id, target, evidence, profile, result), Assessment.class);
    }
    public Map<String, Object> latest(String sourceType, String sourceId) {
        String owner = access.owner();
        String key = UUID.nameUUIDFromBytes((owner + "|" + sourceType + "|" + sourceId).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        var entry = records.entry(Kind.MATCH, key); access.own(entry);
        var assessment = records.resource(entry, Assessment.class);
        boolean stale = !profiles.getConfirmedSnapshot(owner).revision().equals(assessment.value().profile().revision());
        var snap = snapshot(assessment.value().snapshotId()).value();
        Kind kind = switch (sourceType) { case "JD" -> Kind.JD; case "CATALOG" -> Kind.PROFILE; case "RECRUITMENT" -> Kind.RECRUITMENT; default -> throw JobsException.invalid("来源不合法"); };
        var source = records.store().find(kind, sourceId);
        stale |= source.isEmpty() || source.get().revision() != snap.sourceRevision();
        if (source.isPresent() && kind == Kind.RECRUITMENT)
            stale |= !"ACTIVE".equals(catalog.effective(records.resource(source.get(), Posting.class)).value().status());
        return Map.of("assessment", assessment, "stale", stale);
    }
    public String profileRevision() { return profiles.getConfirmedSnapshot(access.owner()).revision(); }
    public record ProfileReadiness(String status) {}
    /** A read-only preflight: guests must not trigger currentUser()'s authentication error. */
    public ProfileReadiness profileReadiness() {
        if (!access.signedIn()) return new ProfileReadiness("LOGIN_REQUIRED");
        try {
            var profile = profiles.getConfirmedSnapshot(access.owner());
            if (profile == null || profile.facts() == null || profile.revision() == null || profile.revision().isBlank())
                return new ProfileReadiness("UNAVAILABLE");
            return new ProfileReadiness(RecommendationEvidence.hasUsableFacts(profile) ? "READY" : "EMPTY");
        } catch (ModuleNotReadyException e) {
            return new ProfileReadiness("NOT_READY");
        } catch (ModuleApiException e) {
            return new ProfileReadiness("PROFILE_NOT_FOUND".equals(e.errorCode()) ? "EMPTY" : "UNAVAILABLE");
        } catch (RuntimeException e) {
            return new ProfileReadiness("UNAVAILABLE");
        }
    }
}
