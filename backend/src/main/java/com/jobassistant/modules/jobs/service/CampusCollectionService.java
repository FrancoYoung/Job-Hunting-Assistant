package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.domain.CampusCollectionModels.*;
import com.jobassistant.modules.jobs.integration.CampusJobsSource;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class CampusCollectionService {
    private final CampusJobsSource source;
    private final CampusJobImporter importer;
    private final JobRecords records;
    private final JobsAccess access;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("jobs-campus-collector").daemon(true).factory());
    private final String bootstrap;
    public CampusCollectionService(CampusJobsSource source, CampusJobImporter importer, JobRecords records, JobsAccess access,
            @Value("${JOBS_CAMPUS_BOOTSTRAP:}") String bootstrap) {
        this.source = source; this.importer = importer; this.records = records; this.access = access; this.bootstrap = bootstrap;
    }
    public List<CampusJobsSource.Source> sources() { access.admin(); return source.sources(); }
    public List<Resource<Batch>> runs() {
        access.admin();
        return records.list(Kind.PUBLIC_COLLECTION, Batch.class).stream()
                .sorted(Comparator.<Resource<Batch>, Instant>comparing(Resource::updatedAt).reversed()).limit(30).toList();
    }
    public Resource<Batch> start(List<String> sources) { access.admin(); return enqueue(sources); }
    private synchronized Resource<Batch> enqueue(List<String> requested) {
        if (requested == null || requested.isEmpty() || requested.size() > 3 || new HashSet<>(requested).size() != requested.size()
                || !source.sources().stream().map(CampusJobsSource.Source::id).toList().containsAll(requested))
            throw JobsException.invalid("请选择一至三个已支持的官方来源");
        var now = Instant.now();
        for (var run : records.list(Kind.PUBLIC_COLLECTION, Batch.class)) {
            if ("RUNNING".equals(run.value().status())) throw new JobsException(409, "JOBS_COLLECTION_RUNNING", "已有采集任务在运行，请查看运行记录");
            if (run.value().startedAt().isAfter(now.minusSeconds(60)) && run.value().results().stream().anyMatch(r -> requested.contains(r.source())))
                throw new JobsException(429, "JOBS_COLLECTION_RATE_LIMIT", "同一来源至少间隔一分钟再采集");
        }
        var results = requested.stream().map(s -> result(s, "QUEUED", "")).toList();
        var run = records.save(Kind.PUBLIC_COLLECTION, JobRecords.id(), "PUBLIC", 0, new Batch("RUNNING", now, null, results), Batch.class);
        worker.submit(() -> execute(run.id()));
        return run;
    }
    private void execute(String id) {
        var run = records.get(Kind.PUBLIC_COLLECTION, id, Batch.class);
        var results = new ArrayList<>(run.value().results());
        for (int i = 0; i < results.size(); i++) {
            String provider = results.get(i).source();
            results.set(i, result(provider, "RUNNING", ""));
            run = save(run, "RUNNING", null, results);
            int created = 0, updated = 0, preserved = 0, skipped = 0, scanned = 0, received = 0;
            int failedDetails = 0, failedPages = 0;
            boolean bounded = false;
            String fetchError = "", importError = "";
            try {
                var fetched = source.fetch(provider);
                scanned = fetched.scanned();
                received = fetched.vacancies().size();
                bounded = fetched.bounded();
                failedDetails = fetched.failedDetails();
                failedPages = fetched.failedPages();
                fetchError = fetched.errorCode();
                var seen = new HashSet<String>();
                for (var vacancy : fetched.vacancies()) {
                    if (Thread.currentThread().isInterrupted()) throw new JobsException(503, "JOBS_COLLECTION_INTERRUPTED", "采集中断");
                    if (!seen.add(vacancy.id())) { skipped++; continue; }
                    try {
                        switch (importer.upsert(provider, vacancy)) {
                            case "CREATED" -> created++;
                            case "UPDATED" -> updated++;
                            case "PRESERVED" -> preserved++;
                            default -> skipped++;
                        }
                    } catch (JobsException | IllegalArgumentException e) { skipped++; importError = "JOBS_SOME_ITEMS_SKIPPED"; }
                }
            } catch (JobsException e) { importError = e.code(); }
            catch (RuntimeException e) { importError = "JOBS_COLLECTION_FAILED"; }
            // Keep the source error even when individual vacancies also fail validation.
            String error = fetchError.isEmpty() ? importError : fetchError;
            boolean hasPartialResult = fetchError.isEmpty() ? created + updated + preserved > 0 : received > 0;
            String status = error.isEmpty() ? "SUCCEEDED" : hasPartialResult ? "PARTIAL" : "FAILED";
            results.set(i, new Result(provider, status, scanned, received, created, updated, preserved, skipped, bounded,
                    error, failedDetails, failedPages));
            run = save(run, "RUNNING", null, results);
        }
        long successes = results.stream().filter(r -> "SUCCEEDED".equals(r.status())).count();
        boolean allFailed = results.stream().allMatch(r -> "FAILED".equals(r.status()));
        save(run, successes == results.size() ? "SUCCEEDED" : allFailed ? "FAILED" : "PARTIAL", Instant.now(), results);
    }
    private Resource<Batch> save(Resource<Batch> run, String status, Instant finished, List<Result> results) {
        return records.save(Kind.PUBLIC_COLLECTION, run.id(), "PUBLIC", run.revision(), new Batch(status, run.value().startedAt(), finished, List.copyOf(results)), Batch.class);
    }
    private static Result result(String provider, String status, String error) { return new Result(provider, status, 0, 0, 0, 0, 0, 0, false, error); }
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void ready() {
        // A stopped process cannot silently leave an eternal RUNNING task behind.
        for (var run : records.list(Kind.PUBLIC_COLLECTION, Batch.class)) if ("RUNNING".equals(run.value().status()))
            save(run, "FAILED", Instant.now(), run.value().results().stream().map(r -> Set.of("QUEUED", "RUNNING").contains(r.status())
                    ? result(r.source(), "FAILED", "JOBS_COLLECTION_INTERRUPTED") : r).toList());
        // Explicit local operator opt-in, never an anonymous HTTP endpoint. Same importer and protection rules.
        if (!bootstrap.isBlank()) enqueue(Arrays.stream(bootstrap.split(",")).map(String::strip).toList());
    }
    @PreDestroy public void close() { worker.shutdownNow(); }
}
