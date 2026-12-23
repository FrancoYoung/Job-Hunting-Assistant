package com.jobassistant.modules.jobs.integration;

import java.util.List;

/** Fixed official public sources. No caller supplied URL or credentials. */
public interface CampusJobsSource {
    record Source(String id, String name, String scope, String url) {}
    record Vacancy(String id, String title, String company, String duties, String requirements,
                   List<String> cities, String employmentType, String publishedDate, String url) {}
    /** A failed request does not invalidate the vacancies fetched from other pages or details. */
    record Fetch(List<Vacancy> vacancies, int scanned, boolean bounded, int failedDetails, int failedPages, String errorCode) {
        public Fetch(List<Vacancy> vacancies, int scanned, boolean bounded) {
            this(vacancies, scanned, bounded, 0, 0, "");
        }
        public Fetch {
            if (errorCode == null || errorCode.isBlank())
                errorCode = failedDetails > 0 || failedPages > 0 ? "JOBS_SOURCE_UNAVAILABLE" : "";
        }
    }
    List<Source> sources();
    Fetch fetch(String source);
}
