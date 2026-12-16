package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.Category;
import com.jobassistant.modules.jobs.domain.JobModels.Posting;
import com.jobassistant.modules.jobs.domain.JobModels.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record MarketHome(int totalJobs, int totalCompanies, List<String> cities, List<Company> companies,
                         List<Job> jobs, List<JobCategory> categories) {
    public record Job(String id, String title, String company, List<String> cities, String employmentType, String categoryId) {}
    public record Company(String name, int jobCount, List<String> cities, String exampleTitle) {}
    public record JobCategory(String id, String name, int jobCount) {}

    static MarketHome from(List<Resource<Posting>> active, List<Resource<Category>> categories) {
        var byCompany = new HashMap<String, List<Job>>();
        var categoryCounts = new HashMap<String, Integer>();
        for (var row : active) {
            var posting = row.value();
            var company = posting.company().strip();
            var evidence = posting.sourceEvidence();
            var job = new Job(row.id(), posting.title(), company, CatalogService.citiesOf(posting),
                    evidence == null ? "" : Objects.toString(evidence.employmentType(), ""),
                    Objects.toString(posting.categoryId(), ""));
            byCompany.computeIfAbsent(company, ignored -> new ArrayList<>()).add(job);
            categoryCounts.merge(job.categoryId(), 1, Integer::sum);
        }
        var ranked = byCompany.entrySet().stream().sorted(
                Map.Entry.<String, List<Job>>comparingByValue(Comparator.comparingInt(List::size)).reversed()
                        .thenComparing(Map.Entry.comparingByKey())).toList();
        var companies = ranked.stream().limit(8).map(entry -> {
            var positions = entry.getValue();
            var cities = positions.stream().flatMap(job -> job.cities().stream()).distinct().limit(3).toList();
            return new Company(entry.getKey(), positions.size(), cities, positions.getFirst().title());
        }).toList();

        // Rotate through companies so a large intake from one employer does not fill the preview.
        var jobs = new ArrayList<Job>();
        int limit = Math.min(6, active.size());
        for (int round = 0; jobs.size() < limit; round++) {
            for (var entry : ranked) {
                if (round < entry.getValue().size()) jobs.add(entry.getValue().get(round));
                if (jobs.size() == limit) break;
            }
        }
        var directions = categories.stream().filter(category -> categoryCounts.containsKey(category.id()))
                .map(category -> new JobCategory(category.id(), category.value().name(), categoryCounts.get(category.id())))
                .sorted(Comparator.comparingInt(JobCategory::jobCount).reversed().thenComparing(JobCategory::id))
                .limit(6).toList();
        var cities = byCompany.values().stream().flatMap(List::stream)
                .flatMap(job -> job.cities().stream()).distinct().sorted().toList();
        return new MarketHome(active.size(), ranked.size(), cities, companies, List.copyOf(jobs), directions);
    }
}
