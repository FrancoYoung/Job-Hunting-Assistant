package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.profile.api.ProfileApi;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class RecommendationService {
    public record Recommendation(Resource<Posting> posting, MatchResult match, List<ConditionCheck> conditions) {}
    private final JobRecords records;
    private final JobsAccess access;
    private final ProfileApi profiles;
    private final EvidenceNormalizer normalizer;
    private final MatchingService matching;
    private final CatalogService catalog;
    public RecommendationService(JobRecords records, JobsAccess access, ProfileApi profiles, EvidenceNormalizer normalizer,
                                 MatchingService matching, CatalogService catalog) {
        this.records = records; this.access = access; this.profiles = profiles; this.normalizer = normalizer; this.matching = matching; this.catalog = catalog;
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction) {
        return recommend(kind, revision, city, direction, "", "");
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction, String keyword, String category) {
        return recommend(kind, revision, city, direction, keyword, category, "");
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction, String keyword, String category, String education) {
        var profile = profiles.getConfirmedSnapshot(access.owner());
        if (!Objects.equals(revision, profile.revision())) throw JobsException.conflict();
        var candidates = catalog.list(kind, keyword, category, direction, city, education, false, 1, 100).items();
        if (candidates.isEmpty()) return List.of();
        Map<String, Requirement> byKey = new TreeMap<>();
        candidates.forEach(c -> c.value().requirements().forEach(r -> byKey.putIfAbsent(r.key(), r)));
        if (byKey.size() > 100) throw JobsException.invalid("候选岗位要求过多，请缩小方向筛选范围");
        var evidence = normalizer.normalize(profile, List.copyOf(byKey.values()));
        var result = candidates.stream().map(c -> new Recommendation(c, matching.match(profile, evidence,
                new TargetRequirements(c.id(), Long.toString(c.revision()), c.value().requirements()), MatchingRule.DRAFT_V1), checks(c.value(), city)))
                .sorted(Comparator.<Recommendation, BigDecimal>comparing(r -> r.match().score(), Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(r -> r.match().evidenceCoverage(), Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(r -> r.posting().id())).toList();
        if (!profile.revision().equals(profiles.getConfirmedSnapshot(access.owner()).revision())) throw JobsException.conflict();
        return result;
    }
    private List<ConditionCheck> checks(Posting p, String city) {
        var c = p.conditions() == null ? new Conditions("", "", "") : p.conditions();
        // B's current public snapshot has no structured education/grade. Never infer them from arbitrary prose.
        var cityCheck = check("城市偏好", c.city(), city);
        if (city != null && !city.isBlank() && c.city() != null && !c.city().isBlank() && !"不限".equals(c.city()))
            cityCheck = new ConditionCheck("城市偏好", c.city(), city, CatalogService.cityMatches(p, city) ? "MATCHED" : "UNMET");
        return List.of(cityCheck, check("学历", c.education(), ""), check("年级", c.grade(), ""));
    }
    private ConditionCheck check(String name, String expected, String actual) {
        expected = Objects.toString(expected, ""); actual = Objects.toString(actual, "");
        String status = expected.equals("不限") ? "UNRESTRICTED" : expected.isBlank() || actual.isBlank() ? "UNKNOWN"
                : expected.equals(actual) ? "MATCHED" : "UNMET";
        return new ConditionCheck(name, expected, actual, status);
    }
}
