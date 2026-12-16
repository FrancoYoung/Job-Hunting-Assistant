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
    private static final Pattern CLAUSE = Pattern.compile("(?i)[。；;！!?？\\n]|(?<=[a-z0-9])\\.(?=\\s|$)|，|,\\s+|,(?=\\p{IsHan})|但是|但|\\bbut\\b|\\bhowever\\b|\\band\\s+(?=(?:led|used|managed|implemented|was|did|never)\\b)");
    private static final Pattern NEGATED = Pattern.compile("(?i)尚未|未曾|没有|未(?:参与|主导|负责|掌握|使用|采用|部署|上线|发布|测试|接触|实施|担任)|不(?:会|熟悉|掌握|负责|具备)|\\b(?:not|never|no|without|cannot)\\b|n['’]t\\b");
    private static final Pattern LEAD = Pattern.compile("(?i)(?<!协助)(?<!支持)(?<!配合)(?:主导|牵头|带领|领导|担任.{0,6}负责人)|\\b(?:led|spearhead(?:ed)?|headed)\\b|\\b(?:served|acted|worked) as (?:the |a )?(?:team|project|technical) lead\\b|\\b(?:lead|leading|manag(?:ed|ing)) (?:the |a )?(?:team|project)\\b");
    private static final Pattern INDEPENDENT = Pattern.compile("(?i)独立(?:完成|负责|设计|实现|开发)|单独(?:完成|开发|负责)|\\b(?:independently|single[- ]handedly|solely)\\b");
    private static final List<Pattern> ACTIONS = List.of(LEAD, INDEPENDENT,
        Pattern.compile("(?i)使用|采用|运用|基于|\\b(?:us(?:e|ed|ing)|utili[sz](?:e|ed|ing)|work(?:ed|ing)? with)\\b"),
        Pattern.compile("(?i)部署|上线|投产|发布|\\b(?:deploy(?:ed|ing|ment)?|releas(?:e|ed|ing))\\b"),
        Pattern.compile("(?i)测试|验证|\\b(?:test(?:s|ed|ing)?|verif(?:y|ied))\\b"));
    private static final Set<String> UNITS = Set.of("percent","ms","s","seconds","second","gb","mb");
    private static final Pattern PROFILE_MONTH = Pattern.compile("(?:[0-9]{4}-[0-9]{2})?");

    private static char previousNonspace(String text, int index) {
        while (index > 0 && Character.isWhitespace(text.charAt(index - 1))) index--;
        return index == 0 ? '\0' : text.charAt(index - 1);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .replaceAll("((?:19|20)\\d{2})\\s*[./年]\\s*(0?[1-9]|1[0-2])\\s*[./月]\\s*(0?[1-9]|[12]\\d|3[01])(?:\\s*日)?(?![0-9])", "$1-$2-$3")
            .replaceAll("((?:19|20)\\d{2})\\s*[./年]\\s*(0?[1-9]|1[0-2])(?:\\s*月)?(?![0-9])", "$1-$2")
            .replaceAll("((?:19|20)\\d{2})-([1-9])(?![0-9])", "$1-0$2")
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

    private record Clause(Set<String> terms, Set<Pattern> actions) {
        static Clause from(String text) {
            var actions = new HashSet<Pattern>();
            for (var action : ACTIONS) if (action.matcher(text).find()) actions.add(action);
            return new Clause(tokens(text, false), actions);
        }

        boolean supports(String term, Set<Pattern> predicates) {
            return (term == null || terms.contains(term)) && actions.containsAll(predicates);
        }
    }

    /** The semantic reviewer handles synonyms. Polarity must agree for each identifiable action and subject. */
    static List<String> unsupported(String claim, List<String> factTexts) {
        var missing = new LinkedHashSet<String>();
        var all = new HashSet<String>();
        var positive = new ArrayList<Clause>();
        var negative = new ArrayList<Clause>();
        for (String source : factTexts) {
            String fact = normalize(source);
            all.addAll(tokens(fact, false));
            if (fact.contains("mastery=NOT_MASTERED")) {
                negative.add(Clause.from(fact));
                continue;
            }
            for (String part : CLAUSE.split(evidenceBody(fact))) {
                if (!part.isBlank()) (NEGATED.matcher(part).find() ? negative : positive).add(Clause.from(part));
            }
        }
        for (String part : CLAUSE.split(normalize(claim))) {
            if (part.isBlank()) continue;
            var details = tokens(part, true);
            for (String term : details) if (!all.contains(term)) missing.add(term);
            var predicates = Clause.from(part).actions();
            boolean denied = NEGATED.matcher(part).find();
            var supporting = denied ? negative : positive;
            var opposing = denied ? positive : negative;
            // With no distinctive subject, check the action itself (e.g. testing versus deployment).
            Collection<String> subjects = details.isEmpty() ? Collections.singletonList(null) : details;
            for (String term : subjects) {
                boolean contradicted = opposing.stream().anyMatch(c -> c.supports(term, predicates));
                boolean deniedSubject = term != null && opposing.stream().anyMatch(c -> c.terms().contains(term))
                    && supporting.stream().noneMatch(c -> c.terms().contains(term));
                boolean requireSupport = denied || contradicted || deniedSubject || supporting.isEmpty()
                    || predicates.contains(LEAD) || predicates.contains(INDEPENDENT);
                if (requireSupport && supporting.stream().noneMatch(c -> c.supports(term, predicates)))
                    missing.add((term == null ? "所述职责" : term) + (denied ? "缺少相应否定依据" : "缺少相应肯定依据"));
            }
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
