package com.jobassistant.modules.jobs.integration;

import java.util.List;

/** Fixed official public sources. No caller supplied URL or credentials. */
public interface CampusJobsSource {
    record Source(String id, String name, String scope, String url) {}
    record Vacancy(String id, String title, String company, String duties, String requirements,
                   List<String> cities, String employmentType, String publishedDate, String url) {}
    record Fetch(List<Vacancy> vacancies, int scanned, boolean bounded) {}
    List<Source> sources();
    Fetch fetch(String source);
}
