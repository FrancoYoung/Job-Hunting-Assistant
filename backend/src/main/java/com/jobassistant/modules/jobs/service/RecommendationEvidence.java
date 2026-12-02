package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.EvidenceBatch;
import com.jobassistant.modules.jobs.domain.EvidenceBatch.SkillEvidence;
import com.jobassistant.modules.jobs.domain.MatchResult;
import com.jobassistant.modules.jobs.domain.MatchResult.MatchStatus;
import com.jobassistant.modules.jobs.domain.Requirement;
import com.jobassistant.modules.profile.api.ConfirmedProfile;
import com.jobassistant.modules.profile.api.ProfileDocument.Mastery;
import com.jobassistant.modules.profile.api.ProfileDocument.Module;
import com.jobassistant.modules.profile.api.ProfileSnapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Conservative evidence for recommendations, derived only from confirmed facts. */
final class RecommendationEvidence {
    private static final Pattern SENTENCE_END = Pattern.compile("[。！？!?；;\\r\\n]+");
    private static final Pattern CLAUSE_END = Pattern.compile("[，,]+");
    private static final Pattern SKILL_SEPARATOR = Pattern.compile("[、,，/；;]+");
    private static final Pattern USE = Pattern.compile(
            "(?:我|本人)用|使用|运用|采用|利用|基于|负责|搭建|编写|开发|部署|实现|维护|设计|完成|调试|"
                    + "\\b(?:used|built|implemented|developed|deployed|maintained|wrote|designed)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern UNRELIABLE = Pattern.compile(
            "没有|从未|未曾|未使用|未采用|未掌握|未参与|未接触|未实际|不会|不懂|不熟悉|不使用|不负责|计划|打算|想学|待学|"
                    + "团队|同学|同事|队友|他人|导师|项目整体|(?:项目|系统|前端|后端|服务端)(?:采用|使用)|"
                    + "\\b(?:not|never|without|plan(?:ned)? to|team|teammates?|colleagues?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> GROUPED_TECHNOLOGY_KEYS = Set.of("programming", "programming_language", "sql", "web", "excel", "design");
    private static final Pattern TECHNOLOGY = Pattern.compile("[A-Za-z][A-Za-z0-9.+#]*(?: [A-Za-z0-9.+#]+){0,2}");

    private record Capability(String key, String label, String sourceQuote) {}
    private record Quote(String factId, String text, Mastery mastery) {}

    private final ProfileSnapshot profile;
    private final List<Quote> quotes = new ArrayList<>();
    private final Map<String, String> titles = new HashMap<>();
    private final Map<Capability, List<SkillEvidence>> cache = new HashMap<>();

    RecommendationEvidence(ProfileSnapshot profile, ConfirmedProfile details) {
        this.profile = profile;
        var confirmed = profile.confirmedExperienceFacts().stream().collect(
                Collectors.toMap(ProfileSnapshot.Fact::factId, ProfileSnapshot.Fact::originalText));
        for (var experience : details.experiences()) {
            var original = confirmed.get(experience.factId());
            if (!experience.confirmed() || original == null) continue;
            titles.put(experience.factId(), experience.title());
            if (experience.module() == Module.SKILL && experience.mastery() != Mastery.UNSPECIFIED && experience.mastery() != null) {
                for (String title : SKILL_SEPARATOR.split(experience.title())) {
                    recordQuote(experience.factId(), title, experience.mastery(), original);
                }
                if (experience.mastery() == Mastery.NOT_MASTERED) continue;
            }
            for (String sentence : SENTENCE_END.split(experience.originalText())) {
                if (UNRELIABLE.matcher(sentence).find()) continue;
                for (String clause : CLAUSE_END.split(sentence)) {
                    if (USE.matcher(clause).find()) recordQuote(experience.factId(), clause, Mastery.UNSPECIFIED, original);
                }
            }
        }
    }

    static boolean hasUsableFacts(ProfileSnapshot profile) {
        return profile.confirmedExperienceFacts().stream().anyMatch(fact -> {
            String text = fact.originalText();
            if (text.isBlank()) return false;
            if (!"SKILL".equalsIgnoreCase(fact.module())) return true;
            return text.endsWith("\nmastery=MASTERED") || (!text.endsWith("\nmastery=NOT_MASTERED")
                    && Arrays.stream(SENTENCE_END.split(text)).anyMatch(RecommendationEvidence::actualUse));
        });
    }

    EvidenceBatch forRequirements(List<Requirement> requirements) {
        var items = requirements.stream().map(r -> new Capability(r.key(), r.label(), r.sourceQuote()))
                .distinct().flatMap(r -> cache.computeIfAbsent(r, this::match).stream()).toList();
        return new EvidenceBatch(profile.profileId(), profile.revision(), "confirmed-facts-v1", items);
    }

    Map<String, String> matchedTitles(MatchResult match) {
        var matches = new HashMap<String, String>();
        for (var item : match.items()) {
            if (item.status() != MatchStatus.MATCHED && item.status() != MatchStatus.PARTIAL) continue;
            for (var evidence : item.evidence()) {
                if (!evidence.explicitlyAbsent() && titles.containsKey(evidence.factId())) {
                    matches.put(evidence.factId(), titles.get(evidence.factId()));
                }
            }
        }
        return Map.copyOf(matches);
    }

    private void recordQuote(String factId, String text, Mastery mastery, String original) {
        var quote = text.strip();
        if (!quote.isBlank() && original.contains(quote)) quotes.add(new Quote(factId, quote, mastery));
    }

    private List<SkillEvidence> match(Capability capability) {
        var terms = new ArrayList<>(List.of(capability.label(), capability.key().replace('_', ' ').replace('-', ' ')));
        // The campus import stores the actual language/tool in the source quote for grouped keys.
        if (GROUPED_TECHNOLOGY_KEYS.contains(capability.key()) && TECHNOLOGY.matcher(capability.sourceQuote()).matches()) {
            terms.add(capability.sourceQuote());
        }
        var patterns = terms.stream().distinct().map(RecommendationEvidence::wholeTerm).toList();
        return quotes.stream().filter(quote -> patterns.stream().anyMatch(pattern -> {
            var match = pattern.matcher(quote.text());
            return quote.mastery() == Mastery.UNSPECIFIED ? match.find() : match.matches();
        })).map(quote -> new SkillEvidence(capability.key(), quote.factId(), quote.text(),
                quote.mastery() == Mastery.UNSPECIFIED ? 2 : null, quote.mastery() == Mastery.NOT_MASTERED)).toList();
    }

    private static Pattern wholeTerm(String term) {
        // Chinese text need not have spaces. Latin identifiers keep their language-name boundaries.
        String word = "[\\p{IsLatin}\\p{N}_+#]";
        return Pattern.compile("(?<!" + word + ")" + Pattern.quote(term.strip()) + "(?!" + word + ")",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static boolean actualUse(String text) {
        return USE.matcher(text).find() && !UNRELIABLE.matcher(text).find();
    }
}
