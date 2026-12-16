package com.jobassistant.modules.resume.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import java.util.*;
import java.util.regex.Pattern;

/** Copy confirmed source text, placing imported headings in their structured fields only once. */
@Service
public class ResumeGenerationService {
    private static final Pattern IMPORTED_DATES = Pattern.compile(
            "(\\d{4})[./年-](\\d{1,2})月?\\s*[-–—~至]\\s*(\\d{4})[./年-](\\d{1,2})月?");

    /** Java and JS share UTF-16 offsets. Keep original evidence and send no second copy of the text. */
    public record Materials(@com.fasterxml.jackson.annotation.JsonUnwrapped ConfirmedProfile profile, Map<String, Integer> bodyOffsets) {}
    public Materials materials(ConfirmedProfile profile) {
        var offsets = new HashMap<String, Integer>();
        for (var experience : profile.experiences()) {
            int offset = bodyOffset(experience);
            if (offset > 0) offsets.put(experience.factId(), offset);
        }
        return new Materials(profile, Map.copyOf(offsets));
    }
    private int bodyOffset(ProfileDocument.Experience fact) {
        if (fact.source() == null || fact.source().origin() == ProfileDocument.Origin.MANUAL) return 0;
        String text = fact.originalText();
        int newline = text.indexOf('\n');
        if (newline < 0 || !text.substring(0, newline).strip().equals(fact.title().strip())) return 0;
        int offset = newline + 1;
        int next = text.indexOf('\n', offset);
        if (next > offset && !fact.startDate().isBlank() && !fact.endDate().isBlank()) {
            var dates = IMPORTED_DATES.matcher(text.substring(offset, next).strip());
            if (dates.matches()
                    && fact.startDate().equals(dates.group(1) + "-" + padMonth(dates.group(2)))
                    && fact.endDate().equals(dates.group(3) + "-" + padMonth(dates.group(4)))) offset = next + 1;
        }
        return text.substring(offset).isBlank() ? 0 : offset;
    }
    private String padMonth(String month) { return month.length() == 1 ? "0" + month : month; }

    public List<ResumeSnapshot.Section> assemble(ConfirmedProfile facts, List<String> selected) {
        var available = new HashMap<String, ProfileDocument.Experience>(); facts.experiences().forEach(f -> available.put(f.factId(), f));
        return selected.stream().map(factId -> {
            var f = available.get(factId);
            if (f == null || !f.confirmed() || (f.module() == ProfileDocument.Module.SKILL && f.mastery() == ProfileDocument.Mastery.NOT_MASTERED)) throw ResumeException.invalid("所选经历未确认或技能明确未掌握。");
            if (f.originalText().isBlank()) throw ResumeException.invalid("所选经历缺少正文，请先补充经历库。");
            return new ResumeSnapshot.Section(UUID.randomUUID().toString(), f.title(), f.originalText().substring(bodyOffset(f)),
                    List.of(f.factId()), f.module().name(), f.organization(), f.startDate(), f.endDate());
        }).toList();
    }
}
