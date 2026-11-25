package com.jobassistant.modules.aitools.service;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Verifiable details that supplement the semantic reviewer for both Chinese and English prose. */
final class ResumeFactClaims {
    private ResumeFactClaims() {}
    private static final Pattern WORD = Pattern.compile("\\.?[a-zA-Z][a-zA-Z0-9]*(?:[._-][a-zA-Z0-9]+)*(?:\\+\\+|#)?");
    private static final Pattern NUMBER = Pattern.compile("(?<![a-zA-Z0-9])[-+]?\\d+(?:,\\d{3})*(?:\\.\\d+)?(?:\\s*(?:%|percent\\b|ms\\b|毫秒|秒|seconds?\\b|s\\b|GB\\b|MB\\b))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_SHAPE = Pattern.compile(".*(?:[a-z][A-Z]|[A-Z]{2}|[0-9+#._]).*");
    private static final Pattern TOOL_SLOT = Pattern.compile("(?i)(?:技术栈|框架|编程语言|使用|采用|熟悉|掌握|集成|基于|\\b(?:using|used|integrated|framework|library|built with|implemented with))\\s*[:：]?\\s*$");
    private static final Set<String> COMMON_TOOL_OBJECTS = Set.of("a","an","the","my","our","their","existing","new","automated","manual","unit","integration",
        "regression","tests","testing","test","data","tools","software","code","feedback","logs","results","scripts","methods","models","multiple","several","standard");
    private static final Set<String> TECHNOLOGIES = Set.of("vue","react","angular","svelte","java","javascript","typescript","python","ruby","rust","golang","sql",
        "kotlin","swift","scala","docker","kubernetes","flink","spark","redis","spring","pytorch","tensorflow","git","linux","node.js","c++","c#",".net");
    private static final Pattern CLAUSE = Pattern.compile("(?i)[。；;！!?？\\n]|(?<=[a-z0-9])\\.(?=\\s|$)|，|,\\s+|但是|但|\\bbut\\b|\\bhowever\\b|\\band\\s+(?=(?:led|used|managed|implemented|was|did|never)\\b)");
    private static final Pattern NEGATED = Pattern.compile("(?i)尚未|未曾|没有|未(?:参与|主导|负责|掌握|使用|接触|实施|担任)|不(?:会|熟悉|掌握|负责|具备)|\\b(?:not|never|no|without|cannot)\\b|n['’]t\\b");
    private static final Pattern LEAD = Pattern.compile("(?i)(?<!协助)(?<!支持)(?<!配合)(?:主导|牵头|带领|领导|担任.{0,6}负责人)|\\b(?:led|spearhead(?:ed)?|headed)\\b|\\b(?:served|acted|worked) as (?:the |a )?(?:team|project|technical) lead\\b|\\b(?:lead|leading|manag(?:ed|ing)) (?:the |a )?(?:team|project)\\b");
    private static final Pattern INDEPENDENT = Pattern.compile("(?i)独立(?:完成|负责|设计|实现|开发)|单独(?:完成|开发|负责)|\\b(?:independently|single[- ]handedly|solely)\\b");
    private static final Set<String> UNITS = Set.of("percent","ms","s","seconds","second","gb","mb");
    private static final Pattern PROFILE_MONTH = Pattern.compile("(?:[0-9]{4}-[0-9]{2})?");

    private static char previousNonspace(String text, int index) {
        while (index > 0 && Character.isWhitespace(text.charAt(index - 1))) index--;
        return index == 0 ? '\0' : text.charAt(index - 1);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .replaceAll("百分之\\s*(\\d+(?:\\.\\d+)?)", "$1%")
            .replaceAll("(?i)\\bVue\\.js\\b", "Vue").replaceAll("(?i)\\bReact\\.js\\b", "React")
            .replaceAll("(?i)\\bJS\\b", "JavaScript").replaceAll("(?i)\\bTS\\b", "TypeScript")
            .replaceAll("(?i)\\bapplication programming interfaces?\\b|应用(?:程序|编程)接口", "API")
            .replaceAll("(?i)\\buser interfaces?\\b|用户界面", "UI");
    }
    private static Set<String> tokens(String text, boolean onlyDistinctive) {
        var terms = new LinkedHashSet<String>();
        var numbers = NUMBER.matcher(text);
        while (numbers.find()) {
            String n = numbers.group().toLowerCase(Locale.ROOT).replaceAll("[\\s,]", "")
                .replace("percent", "%").replace("毫秒", "ms").replace("seconds", "s").replace("second", "s").replace("秒", "s");
            terms.add(n);
        }
        var words = WORD.matcher(text);
        while (words.find()) {
            String word = words.group(), key = word.toLowerCase(Locale.ROOT);
            char previous = previousNonspace(text, words.start());
            if (UNITS.contains(key) && Character.isDigit(previous)) continue;
            boolean tool = TOOL_SLOT.matcher(text.substring(Math.max(0, words.start() - 35), words.start())).find()
                && !COMMON_TOOL_OBJECTS.contains(key) && !modifiesCommonNoun(text, words.end());
            boolean proper = Character.isUpperCase(word.charAt(0)) && Character.isLetterOrDigit(previous) && !word.equals("I");
            if (!onlyDistinctive || TECHNOLOGIES.contains(key) || CODE_SHAPE.matcher(word).matches() || tool || proper) terms.add(key);
        }
        return terms;
    }
    private static boolean modifiesCommonNoun(String text, int end) {
        if (end == text.length() || !Character.isWhitespace(text.charAt(end))) return false;
        var following = WORD.matcher(text);
        following.region(end + 1, Math.min(text.length(), end + 28));
        return following.lookingAt() && COMMON_TOOL_OBJECTS.contains(following.group().toLowerCase(Locale.ROOT));
    }

    // B serializes metadata on four lines before the source prose. A skill in a heading
    // names the subject but does not override an explicit denial in that prose.
    private static String evidenceBody(String fact) {
        var fields = fact.split("\n", 5);
        if (fields.length == 5 && PROFILE_MONTH.matcher(fields[2]).matches() && PROFILE_MONTH.matcher(fields[3]).matches()) {
            return fields[4].replaceFirst("(?m)^mastery=(?:MASTERED|UNSPECIFIED|NOT_MASTERED)$", "");
        }
        return fact;
    }

    static Set<String> missingDetails(String text, List<String> sources) {
        var missing = new LinkedHashSet<String>();
        for (String clause : CLAUSE.split(normalize(text))) missing.addAll(tokens(clause, true));
        for (String source : sources) missing.removeAll(tokens(normalize(source), false));
        return missing;
    }

    /** The independent reviewer handles semantic equivalence. Only distinctive details require lexical support. */
    static List<String> unsupported(String claim, List<String> factTexts) {
        var missing = new LinkedHashSet<String>();
        var facts = factTexts.stream().map(ResumeFactClaims::normalize).toList();
        var all = new HashSet<String>();
        var positive = new HashSet<String>();
        var negative = new HashSet<String>();
        var affirmativeClauses = new ArrayList<String>();
        boolean hasNegativeEvidence = false;
        for (String fact : facts) {
            boolean notMastered = fact.contains("mastery=NOT_MASTERED");
            Set<String> factTerms = tokens(fact, false);
            all.addAll(factTerms);
            if (notMastered) { negative.addAll(factTerms); hasNegativeEvidence = true; continue; }
            for (String clause : CLAUSE.split(evidenceBody(fact))) {
                if (clause.isBlank()) continue;
                Set<String> words = tokens(clause, false);
                if (NEGATED.matcher(clause).find()) { negative.addAll(words); hasNegativeEvidence = true; }
                else { positive.addAll(words); affirmativeClauses.add(clause); }
            }
        }
        for (String clause : CLAUSE.split(normalize(claim))) {
            var details = tokens(clause, true);
            for (String term : details) if (!all.contains(term)) missing.add(term);
            if (clause.isBlank() || NEGATED.matcher(clause).find()) continue;
            if (hasNegativeEvidence && affirmativeClauses.isEmpty()) missing.add("原依据仅有否定表述");
            for (String term : details)
                if (negative.contains(term) && !positive.contains(term)) missing.add(term + "（依据为否定表述）");
            if (LEAD.matcher(clause).find() && affirmativeClauses.stream().noneMatch(c -> LEAD.matcher(c).find())) missing.add("主导职责");
            if (INDEPENDENT.matcher(clause).find() && affirmativeClauses.stream().noneMatch(c -> INDEPENDENT.matcher(c).find())) missing.add("独立负责");
        }
        return List.copyOf(missing);
    }

    static boolean coversRequirement(String requirement, String status, List<String> cited) {
        var required = tokens(normalize(requirement), true);
        if (required.isEmpty()) return true;
        var present = new HashSet<String>();
        for (String quote : cited) {
            for (String clause : CLAUSE.split(normalize(quote)))
                if (!NEGATED.matcher(clause).find()) present.addAll(tokens(clause, false));
        }
        return "FULL".equals(status) ? present.containsAll(required) : required.stream().anyMatch(present::contains);
    }
}
