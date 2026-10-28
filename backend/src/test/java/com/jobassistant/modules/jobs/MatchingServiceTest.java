package com.jobassistant.modules.jobs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.EvidenceBatch.SkillEvidence;
import com.jobassistant.modules.jobs.domain.MatchResult.*;
import com.jobassistant.modules.jobs.domain.Requirement.Group;
import com.jobassistant.modules.jobs.service.MatchingService;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.profile.api.ProfileSnapshot.Fact;
import static org.assertj.core.api.Assertions.*;

class MatchingServiceTest {
    private final MatchingService service = new MatchingService();
    private final List<Requirement> standard = List.of(
            req("java", Group.CORE), req("spring_boot", Group.CORE), req("mysql", Group.CORE),
            req("redis", Group.BONUS), req("docker", Group.BONUS));

    private Requirement req(String key, Group group) {
        return new Requirement(key, key, key, group, 1, null, "岗位要求 " + key, "学习 " + key);
    }

    private Fact fact(String key) { return new Fact(key, "project", "在课程项目中使用了 " + key, true); }
    private SkillEvidence evidence(String key) {
        return new SkillEvidence(key, key, "在课程项目中使用了 " + key, null, false);
    }

    private MatchResult run(List<Requirement> requirements, List<Fact> facts, List<SkillEvidence> evidence) {
        return service.match(new ProfileSnapshot("p1", "r1", facts),
                new EvidenceBatch("p1", "r1", "normalization-test-v1", evidence),
                new TargetRequirements("target1", "t1", requirements), MatchingRule.DRAFT_V1);
    }

    private MatchResult standard(String... keys) {
        return run(standard, List.of(keys).stream().map(this::fact).toList(),
                List.of(keys).stream().map(this::evidence).toList());
    }

    @Test void documentedExamplesAndUnknownDenominator() {
        assertThat(standard("java", "spring_boot", "mysql").score()).isEqualByComparingTo("80.0");
        assertThat(standard("java", "mysql", "redis").score()).isEqualByComparingTo("63.3");
        assertThat(standard("java", "spring_boot", "mysql", "redis", "docker").score()).isEqualByComparingTo("100.0");
        var empty = standard();
        assertThat(empty.score()).isEqualByComparingTo("0.0");
        assertThat(empty.evidenceCoverage()).isEqualByComparingTo("0.0");
        assertThat(empty.items()).allSatisfy(i -> {
            assertThat(i.status()).isEqualTo(MatchStatus.UNKNOWN);
            assertThat(i.action()).isEqualTo(Action.SUPPLEMENT_FACTS);
            assertThat(i.nextStep()).contains("是否有相关经历");
        });
    }

    @Test void noRequirementsIsNotComputable() {
        var result = run(List.of(), List.of(), List.of());
        assertThat(result.status()).isEqualTo(CalculationStatus.NOT_COMPUTABLE);
        assertThat(result.score()).isNull();
        assertThat(result.evidenceCoverage()).isNull();
    }

    @Test void singleGroupIsReweightedAndUnknownGroupIsNotDropped() {
        for (var group : Group.values()) {
            var result = run(List.of(req("java", group)), List.of(fact("java")), List.of(evidence("java")));
            assertThat(result.score()).isEqualByComparingTo("100.0");
        }
        assertThat(standard("redis", "docker").score()).isEqualByComparingTo("20.0");
    }

    @Test void explicitLevelsControlPartialCreditAndMissingLevelStaysUnknown() {
        var required = new Requirement("r", "java", "熟练使用 Java", Group.CORE, 1, 3, "", "学习建议");
        for (int level = 1; level <= 3; level++) {
            var result = run(List.of(required), List.of(fact("java")), List.of(
                    new SkillEvidence("java", "java", fact("java").originalText(), level, false)));
            assertThat(result.score()).isEqualByComparingTo(Integer.toString((level - 1) * 50));
        }
        var unknown = run(List.of(required), List.of(fact("java")), List.of(evidence("java"))).items().getFirst();
        assertThat(unknown.status()).isEqualTo(MatchStatus.UNKNOWN);
        assertThat(unknown.reason()).isEqualTo(Reason.UNKNOWN_LEVEL);
        assertThat(unknown.action()).isEqualTo(Action.SUPPLEMENT_FACTS);
    }

    @Test void invalidReferencesCannotIncreaseScore() {
        var unconfirmed = new Fact("java", "skills", "使用过 java", false);
        var result = run(standard, List.of(unconfirmed, fact("mysql")), List.of(
                new SkillEvidence("java", "java", "使用过 java", null, false),
                new SkillEvidence("mysql", "mysql", "做过性能优化提升 30%", null, false),
                new SkillEvidence("redis", "missing", "使用过 redis", null, false)));
        assertThat(result.score()).isEqualByComparingTo("0");
        assertThat(result.rejectedEvidence()).extracting(RejectedEvidence::reason)
                .containsExactlyInAnyOrder(Rejection.FACT_NOT_FOUND, Rejection.FACT_UNCONFIRMED, Rejection.QUOTE_MISMATCH);
        assertThat(result.items()).allSatisfy(i -> assertThat(i.evidence()).isEmpty());
    }

    @Test void explicitAbsenceIsDifferentFromMissingEvidence() {
        var fact = new Fact("no-redis", "skills", "我没有 Redis 使用经验", true);
        var result = run(List.of(req("redis", Group.CORE)), List.of(fact), List.of(
                new SkillEvidence("redis", fact.factId(), fact.originalText(), null, true)));
        var item = result.items().getFirst();
        assertThat(item.status()).isEqualTo(MatchStatus.UNMET);
        assertThat(item.reason()).isEqualTo(Reason.EXPLICIT_ABSENCE);
        assertThat(item.action()).isEqualTo(Action.LEARN);
        assertThat(item.nextStep()).isEqualTo("学习 redis");
        assertThat(result.evidenceCoverage()).isEqualByComparingTo("100");
    }

    @Test void contradictoryFactsRequireConfirmationInsteadOfSelectingPositiveEvidence() {
        var denial = new Fact("denial", "skills", "尚未学习 java", true);
        var result = run(List.of(req("java", Group.CORE)), List.of(fact("java"), denial), List.of(
                evidence("java"), new SkillEvidence("java", "denial", denial.originalText(), null, true)));
        var item = result.items().getFirst();
        assertThat(result.score()).isEqualByComparingTo("0");
        assertThat(item.reason()).isEqualTo(Reason.CONFLICT);
        assertThat(item.action()).isEqualTo(Action.RESOLVE_CONFLICT);
        assertThat(item.evidence()).hasSize(2);
    }

    @Test void broadSkillAndSimilarNamesDoNotSatisfySpecificCapability() {
        var requirements = List.of(req("java", Group.CORE), req("mysql.index_optimization", Group.CORE));
        var result = run(requirements, List.of(fact("javascript"), fact("mysql")),
                List.of(evidence("javascript"), evidence("mysql")));
        assertThat(result.score()).isEqualByComparingTo("0");
        assertThat(result.items()).allSatisfy(i -> assertThat(i.reason()).isEqualTo(Reason.NO_EVIDENCE));
    }

    @Test void duplicateRequirementsAndEvidenceAreNotDoubleCounted() {
        var duplicate = new Requirement("duplicate", "java", "Java 加分", Group.BONUS, 1, null, "", "");
        var result = run(List.of(req("java", Group.CORE), req("mysql", Group.CORE), duplicate),
                List.of(fact("java")), List.of(evidence("java"), evidence("java")));
        assertThat(result.score()).isEqualByComparingTo("50");
        assertThat(result.items()).hasSize(2);
        assertThat(result.items().getFirst().requirement().group()).isEqualTo(Group.CORE);
        assertThat(result.items().getFirst().evidence()).hasSize(1);
    }

    @Test void explicitItemWeightsAndRuleWeightsAreApplied() {
        var heavy = new Requirement("java", "java", "Java", Group.CORE, 3, null, "", "");
        assertThat(run(List.of(heavy, req("mysql", Group.CORE)), List.of(fact("java")),
                List.of(evidence("java"))).score()).isEqualByComparingTo("75");
        var result = service.match(new ProfileSnapshot("p1", "r1", List.of(fact("java"))),
                new EvidenceBatch("p1", "r1", "v1", List.of(evidence("java"))),
                new TargetRequirements("t1", "r1", List.of(req("java", Group.CORE), req("redis", Group.BONUS))),
                new MatchingRule("custom-70-30", 70, 30));
        assertThat(result.score()).isEqualByComparingTo("70");
        assertThat(result.rule().version()).isEqualTo("custom-70-30");
    }

    @Test void mergingDuplicateLevelsIsNullSafeAndKeepsStrongestExplicitRequirement() {
        for (Integer first : java.util.Arrays.asList(null, 1, 3)) {
            for (Integer second : java.util.Arrays.asList(null, 1, 3)) {
                var requirements = List.of(
                        new Requirement("a", "java", "Java", Group.BONUS, 1, first, "", ""),
                        new Requirement("b", "java", "Java 核心", Group.CORE, 2, second, "", ""));
                var result = run(requirements, List.of(), List.of());
                var merged = result.items().getFirst().requirement();
                assertThat(merged.group()).isEqualTo(Group.CORE);
                assertThat(merged.weight()).isEqualTo(2);
                Integer expected = first;
                if (expected == null) expected = second;
                else if (second != null) expected = Math.max(expected, second);
                assertThat(merged.requiredLevel()).isEqualTo(expected);
                assertThat(run(List.of(requirements.get(1), requirements.get(0)), List.of(), List.of()))
                        .isEqualTo(result);
            }
        }
    }

    @Test void orderDoesNotAffectResultAndInputsAreNotMutated() {
        var requirements = new ArrayList<>(standard);
        var facts = new ArrayList<>(List.of(fact("java"), fact("redis")));
        var evidence = new ArrayList<>(List.of(evidence("java"), evidence("redis")));
        var first = run(requirements, facts, evidence);
        assertThat(requirements).containsExactlyElementsOf(standard);
        Collections.reverse(requirements);
        Collections.reverse(facts);
        Collections.reverse(evidence);
        assertThat(run(requirements, facts, evidence)).isEqualTo(first);
        assertThat(first.profileRevision()).isEqualTo("r1");
        assertThat(first.targetRevision()).isEqualTo("t1");
        assertThat(first.normalizationVersion()).isEqualTo("normalization-test-v1");
        assertThatThrownBy(() -> first.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void staleOrForeignEvidenceIsRejected() {
        var target = new TargetRequirements("t", "v1", standard);
        for (var batch : List.of(new EvidenceBatch("p1", "old", "v1", List.of()),
                new EvidenceBatch("other", "r1", "v1", List.of()))) {
            assertThatThrownBy(() -> service.match(new ProfileSnapshot("p1", "r1", List.of()), batch,
                    target, MatchingRule.DRAFT_V1)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void malformedConfigurationAndAmbiguousIdsFailExplicitly() {
        assertThatThrownBy(() -> new MatchingRule("v1", -1, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MatchingRule("v1", 80, 30)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Requirement("r", "java", "Java", Group.CORE, 0, null, "", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SkillEvidence("java", "f1", " ", null, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SkillEvidence("java", "f1", "Java", 4, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SkillEvidence("java", "f1", "Java", 1, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> run(List.of(req("java", Group.CORE), req("java", Group.BONUS)), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> run(standard, List.of(fact("java"), fact("java")), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
