package com.jobassistant.modules.profile.api;

import java.util.ArrayList;
import java.util.List;

/** The mandatory categories do not require internships, research or competitions. */
public record ProfileCheck(boolean complete, List<Missing> missing) {
    public record Missing(String field, String message) {}

    public static ProfileCheck inspect(ProfileDocument draft) {
        var missing = new ArrayList<Missing>();
        var basic = draft.basics();
        if (!basic.confirmed() || basic.name().isBlank()) missing.add(new Missing("basics", "填写并确认姓名"));
        if (!basic.confirmed() || (basic.phone().isBlank() && basic.email().isBlank())) missing.add(new Missing("contact", "填写并确认至少一种联系方式"));
        if (draft.experiences().stream().noneMatch(e -> e.confirmed() && e.module() == ProfileDocument.Module.EDUCATION))
            missing.add(new Missing("education", "添加并确认教育经历"));
        if (!draft.preferences().confirmed() || draft.preferences().directions().isEmpty())
            missing.add(new Missing("preferences", "填写并确认至少一个求职方向"));
        if (draft.experiences().stream().noneMatch(e -> e.confirmed() && switch (e.module()) {
            case PROJECT, INTERNSHIP, RESEARCH, COMPETITION, CAMPUS, CUSTOM -> !e.originalText().isBlank();
            default -> false;
        })) missing.add(new Missing("experience", "添加并确认一项展示经历，课程项目也可以"));
        return new ProfileCheck(missing.isEmpty(), List.copyOf(missing));
    }
}
