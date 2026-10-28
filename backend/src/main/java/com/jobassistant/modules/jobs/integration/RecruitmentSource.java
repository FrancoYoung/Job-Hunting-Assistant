package com.jobassistant.modules.jobs.integration;

import java.util.List;

public interface RecruitmentSource {
    record Vacancy(String sourceKey, String title, String company, String city, String rawJd, String sourceUrl) {}
    String name();
    boolean configured();
    List<Vacancy> fetch();
}
