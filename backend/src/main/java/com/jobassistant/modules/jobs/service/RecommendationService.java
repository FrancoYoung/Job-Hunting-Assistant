package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.domain.MatchResult.MatchStatus;
import com.jobassistant.modules.profile.api.ConfirmedProfile;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.api.ProfileDocument.Preferences;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.shared.error.ModuleApiException;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class RecommendationService {
    private static final int ALTERNATIVE_TARGET = 5;
    public enum Basis { EXPERIENCE, PREFERENCE, DISCOVERY }
    public record Recommendation(Resource<Posting> posting, MatchResult match, List<ConditionCheck> conditions,
                                 Map<String, String> experienceTitles, Basis basis) {}
    private final JobsAccess access;
    private final ProfileApi profiles;
    private final MatchingService matching;
    private final CatalogService catalog;
    public RecommendationService(JobsAccess access, ProfileApi profiles, MatchingService matching, CatalogService catalog) {
        this.access = access;
        this.profiles = profiles;
        this.matching = matching;
        this.catalog = catalog;
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction) {
        return recommend(kind, revision, city, direction, "", "");
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction, String keyword, String category) {
        return recommend(kind, revision, city, direction, keyword, category, "");
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction, String keyword, String category, String education) {
        return recommend(kind, revision, city, direction, keyword, category, education, false);
    }
    public List<Recommendation> recommend(Kind kind, String revision, String city, String direction,
                                          String keyword, String category, String education, boolean includeAlternatives) {
        String owner = access.owner();
        boolean useCurrentRevision = includeAlternatives && revision == null;
        var profile = snapshot(owner, useCurrentRevision);
        if (!useCurrentRevision && !Objects.equals(revision, profile.revision())) throw JobsException.conflict();
        boolean hasExperience = profile != null && RecommendationEvidence.hasUsableFacts(profile);
        if (!hasExperience && !includeAlternatives) return List.of();

        var details = profile == null ? null : currentDetails(owner, profile);
        var preferences = details == null ? ProfileDocument.empty().preferences() : details.preferences();
        var directionNames = directionNames(direction, preferences, includeAlternatives);
        var candidates = catalog.filteredPostings(kind, keyword, category, direction, city, education, false);
        var ranked = hasExperience ? rankExperience(candidates, profile, details, city, direction, directionNames) : List.<Recommendation>of();
        if (includeAlternatives && ranked.size() < ALTERNATIVE_TARGET) {
            ranked = addAlternatives(ranked, candidates, details, preferences, directionNames);
        }
        var current = snapshot(owner, true);
        if (profile == null ? current != null : current == null || !sameRevision(profile, current.profileId(), current.revision()))
            throw JobsException.conflict();
        return ranked;
    }

    private List<Recommendation> rankExperience(List<Resource<Posting>> candidates, ProfileSnapshot profile, ConfirmedProfile details,
                                                String city, String direction, Map<String, String> directionNames) {
        var evidence = new RecommendationEvidence(profile, details);
        var result = new ArrayList<Recommendation>();
        for (var posting : candidates) {
            var requirements = posting.value().requirements();
            var batch = evidence.forRequirements(requirements);
            if (batch.items().stream().noneMatch(item -> !item.explicitlyAbsent())) continue;
            var match = matching.match(profile, batch,
                    new TargetRequirements(posting.id(), Long.toString(posting.revision()), requirements), MatchingRule.DRAFT_V1);
            if (match.items().stream().noneMatch(item -> item.status() == MatchStatus.MATCHED || item.status() == MatchStatus.PARTIAL)) continue;
            result.add(new Recommendation(posting, match, checks(posting.value(), city, direction, directionNames, details, details.preferences()),
                    evidence.matchedTitles(match), Basis.EXPERIENCE));
        }
        return result.stream()
                .sorted(Comparator.comparing((Recommendation r) -> r.match().score(), Comparator.reverseOrder())
                        .thenComparing(RecommendationService::directionMatched, Comparator.reverseOrder())
                        .thenComparing(RecommendationService::preferenceMatches, Comparator.reverseOrder())
                        .thenComparing(r -> r.match().evidenceCoverage(), Comparator.reverseOrder())
                        .thenComparing(r -> r.posting().id()))
                .limit(100).toList();
    }

    private List<Recommendation> addAlternatives(List<Recommendation> ranked, List<Resource<Posting>> candidates,
                                                 ConfirmedProfile details, Preferences preferences, Map<String, String> directionNames) {
        var selected = new HashSet<String>();
        ranked.forEach(item -> selected.add(item.posting().id()));
        var result = new ArrayList<>(ranked);
        // The catalog already sorted candidates newest first; preserve that order within equal preference tiers.
        candidates.stream().filter(posting -> !selected.contains(posting.id())).map(posting -> {
            // The catalog has already applied explicit filters. Only saved preferences distinguish the two bases.
            var conditions = checks(posting.value(), "", "", directionNames, details, preferences);
            var basis = conditions.stream().anyMatch(c -> "MATCHED".equals(c.status())) ? Basis.PREFERENCE : Basis.DISCOVERY;
            return new Recommendation(posting, null, conditions, Map.of(), basis);
        }).sorted(Comparator.comparing((Recommendation item) -> item.basis() != Basis.PREFERENCE)
                        .thenComparing(RecommendationService::directionMatched, Comparator.reverseOrder())
                        .thenComparing(RecommendationService::preferenceMatches, Comparator.reverseOrder()))
                .limit(ALTERNATIVE_TARGET - ranked.size()).forEach(result::add);
        return List.copyOf(result);
    }

    private Map<String, String> directionNames(String direction, Preferences preferences, boolean includeAlternatives) {
        var names = new HashMap<String, String>();
        if ((includeAlternatives || !specified(direction)) && preferences.confirmed() && !preferences.directions().isEmpty()) {
            for (var entry : catalog.filteredPostings(Kind.PROFILE, "", "", "", "", "", false)) {
                names.put(entry.id(), entry.value().title());
            }
        }
        return names;
    }

    private ProfileSnapshot snapshot(String owner, boolean allowMissing) {
        try {
            var profile = profiles.getConfirmedSnapshot(owner);
            if (profile == null) throw profileUnavailable();
            return profile;
        } catch (ModuleApiException error) {
            if (allowMissing && profileMissing(error)) return null;
            throw error;
        }
    }

    private ConfirmedProfile currentDetails(String owner, ProfileSnapshot profile) {
        try {
            var details = profiles.getConfirmedDetails(owner);
            if (details == null) throw profileUnavailable();
            if (!sameRevision(profile, details.profileId(), details.revision())) throw JobsException.conflict();
            return details;
        } catch (ModuleApiException error) {
            if (profileMissing(error)) throw JobsException.conflict();
            throw error;
        }
    }

    private static boolean sameRevision(ProfileSnapshot profile, String profileId, String revision) {
        return profile.profileId().equals(profileId) && profile.revision().equals(revision);
    }

    private static boolean profileMissing(ModuleApiException error) {
        return error.httpStatus() == 404 && "PROFILE_NOT_FOUND".equals(error.errorCode());
    }

    private static JobsException profileUnavailable() {
        return new JobsException(503, "JOBS_PROFILE_UNAVAILABLE", "个人经历暂不可用，请稍后重试");
    }

    private static int preferenceMatches(Recommendation recommendation) {
        return (int) recommendation.conditions().stream().filter(c -> "MATCHED".equals(c.status())).count();
    }

    private static int directionMatched(Recommendation recommendation) {
        return recommendation.conditions().stream()
                .anyMatch(c -> "求职方向".equals(c.field()) && "MATCHED".equals(c.status())) ? 1 : 0;
    }

    private List<ConditionCheck> checks(Posting p, String city, String direction, Map<String, String> directionNames,
                                        ConfirmedProfile details, Preferences preferences) {
        var c = p.conditions() == null ? new Conditions("", "", "") : p.conditions();
        var preferredCities = specified(city) ? List.of(city) : preferences.confirmed() ? preferences.cities() : List.<String>of();
        var expectedCity = specified(c.city()) ? c.city() : String.join("、", CatalogService.citiesOf(p));
        var cities = preferredCities.stream().anyMatch(value -> CatalogService.cityMatches(p, value));
        var educationActual = confirmedEducation(details);
        var educationMatches = specified(educationActual) && educationSatisfies(c.education(), educationActual);
        var conditions = new ArrayList<>(List.of(
                check("城市偏好", expectedCity, String.join("、", preferredCities), cities),
                check("学历", c.education(), educationActual, educationMatches), check("年级", c.grade(), "", false)));
        if (!preferences.confirmed()) return List.copyOf(conditions);

        if (!specified(direction) && !preferences.directions().isEmpty()) {
            var roleName = directionNames.getOrDefault(p.directionId(), p.title());
            boolean preferredDirection = preferences.directions().stream().anyMatch(value ->
                    matchesDirection(p, roleName, value));
            conditions.add(check("求职方向", roleName, String.join("、", preferences.directions()), preferredDirection));
        }
        if (preferences.jobType() != null) {
            String preferredType = switch (preferences.jobType()) {
                case INTERNSHIP -> "实习";
                case CAMPUS -> "校招";
            };
            String sourceType = p.sourceEvidence() == null ? "" : Objects.toString(p.sourceEvidence().employmentType(), "");
            boolean matches = sourceType.contains(preferredType) || ("校招".equals(preferredType) && sourceType.contains("应届"));
            conditions.add(check("求职类型", sourceType, preferredType, matches));
        }
        return List.copyOf(conditions);
    }

    private static boolean matchesDirection(Posting p, String roleName, String preferred) {
        if (!specified(preferred)) return false;
        if (Objects.equals(p.directionId(), preferred) || containsDirection(roleName, preferred) || containsDirection(p.title(), preferred))
            return true;
        String pref = preferred.strip().toLowerCase(Locale.ROOT);
        String target = (Objects.toString(p.directionId(), "") + " " + Objects.toString(roleName, "") + " " + Objects.toString(p.title(), ""))
                .toLowerCase(Locale.ROOT);
        if (pref.matches(".*(后端|后台|服务端|backend|软件开发|软件研发).*")) {
            String dirAndRole = (Objects.toString(p.directionId(), "") + " " + Objects.toString(roleName, "")).toLowerCase(Locale.ROOT);
            String titleOnly = Objects.toString(p.title(), "").toLowerCase(Locale.ROOT);
            return dirAndRole.matches(".*(backend|后端|后台|服务端|软件开发|软件研发).*")
                    || titleOnly.matches(".*(backend|后端|后台|服务端|软件开发|软件研发|java|golang|c\\+\\+).*");
        }
        if (pref.matches(".*(前端|frontend|web).*"))
            return target.matches(".*(frontend|前端|web).*");
        if (pref.matches(".*(算法|机器学习|人工智能|ai|大模型|深度学习|nlp|cv).*"))
            return target.matches(".*(machine-learning|算法|机器学习|人工智能|大模型|深度学习).*");
        if (pref.matches(".*(数据开发|数据工程|数仓|大数据).*"))
            return target.matches(".*(data-engineering|数据工程|数据开发|大数据|数仓).*");
        if (pref.matches(".*(数据分析|商业分析|数据运营).*"))
            return target.matches(".*(data-analysis|数据分析|商业分析).*");
        if (pref.matches(".*(测试|测开|质量保障|qa).*"))
            return target.matches(".*(testing|测试|测开|质量保障).*");
        if (pref.matches(".*(客户端|移动端|android|ios|mobile).*"))
            return target.matches(".*(mobile|客户端|移动端|android|ios).*");
        if (pref.matches(".*(产品).*")) return target.matches(".*(product|产品).*");
        if (pref.matches(".*(设计|ui|ux|交互|视觉).*")) return target.matches(".*(design|设计|交互|视觉).*");
        if (pref.matches(".*(运营).*")) return target.matches(".*(operations|运营).*");
        if (pref.matches(".*(人力|hr|招聘).*")) return target.matches(".*(hr|人力|招聘).*");
        if (pref.matches(".*(市场|营销|商务|品牌).*")) return target.matches(".*(marketing|市场|营销|商务|品牌).*");
        return false;
    }

    private static String confirmedEducation(ConfirmedProfile details) {
        if (details == null || details.experiences() == null) return "";
        int bestRank = 0;
        String bestLabel = "";
        for (var exp : details.experiences()) {
            if (!exp.confirmed() || exp.module() != ProfileDocument.Module.EDUCATION) continue;
            String text = (Objects.toString(exp.title(), "") + " " + Objects.toString(exp.originalText(), ""));
            int rank = educationRank(text);
            if (rank > bestRank) {
                bestRank = rank;
                bestLabel = switch (rank) { case 4 -> "博士"; case 3 -> "硕士"; case 2 -> "本科"; case 1 -> "大专"; default -> ""; };
            }
        }
        return bestLabel;
    }

    private static int educationRank(String text) {
        if (text == null || text.isBlank()) return 0;
        if (text.contains("博士")) return 4;
        if (text.contains("硕士") || text.contains("研究生")) return 3;
        if (text.contains("本科") || text.contains("学士")) return 2;
        if (text.contains("大专") || text.contains("专科")) return 1;
        return 0;
    }

    private static boolean educationSatisfies(String expected, String actual) {
        int req = educationRank(expected), act = educationRank(actual);
        if (req == 0 || act == 0) return false;
        return act >= req;
    }

    private static boolean containsDirection(String candidate, String preferred) {
        return specified(candidate) && specified(preferred)
                && candidate.toLowerCase(Locale.ROOT).contains(preferred.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean specified(String value) { return value != null && !value.isBlank(); }

    private ConditionCheck check(String name, String expected, String actual, boolean matches) {
        expected = Objects.toString(expected, ""); actual = Objects.toString(actual, "");
        String status = expected.equals("不限") ? "UNRESTRICTED" : expected.isBlank() || actual.isBlank() ? "UNKNOWN"
                : matches ? "MATCHED" : "UNMET";
        return new ConditionCheck(name, expected, actual, status);
    }
}
