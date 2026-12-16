package com.jobassistant.modules.jobs.web;

import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.service.*;
import com.jobassistant.modules.jobs.integration.*;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/jobs")
public class JobsBusinessController {
    private final CatalogService catalog; private final JobsService jobs; private final JdParserService jd;
    private final RecruitmentService recruitment; private final RecommendationService recommendations;
    private final JobRecords records; private final JobsAiClient ai; private final RecruitmentSource source;
    private final CatalogSeedService seeds;
    public JobsBusinessController(CatalogService catalog, JobsService jobs, JdParserService jd, RecruitmentService recruitment,
                                  RecommendationService recommendations, JobRecords records, JobsAiClient ai, RecruitmentSource source, CatalogSeedService seeds) {
        this.catalog = catalog; this.jobs = jobs; this.jd = jd; this.recruitment = recruitment;
        this.recommendations = recommendations; this.records = records; this.ai = ai; this.source = source;
        this.seeds = seeds;
    }
    public record Edit<T>(long baseRevision, T value) {}
    public record TextInput(String rawText) {}
    public record Revision(long baseRevision) {}
    public record Selection(String sourceType, String sourceId, long sourceRevision) {}
    public record MatchInput(String snapshotId, String expectedProfileRevision) {}
    public record RecommendationInput(String expectedProfileRevision, String city, String directionId, String keyword,
                                      String categoryId, String education, Boolean includeAlternatives) {}
    @GetMapping("/capabilities") public ApiResponse<?> capabilities() {
        return ApiResponse.ok(Map.of("storage", records.store().mode(), "aiConfigured", ai.configured(), "sourceConfigured", source.configured()));
    }
    @GetMapping("/categories") public ApiResponse<?> categories() { return ApiResponse.ok(catalog.categories()); }
    @GetMapping("/market-home") public ApiResponse<MarketHome> marketHome() { return ApiResponse.ok(catalog.marketHome()); }
    @PostMapping("/admin/seed-catalog") public ApiResponse<?> seed() { return ApiResponse.ok(Map.of("created", seeds.seed())); }
    @PostMapping("/admin/categories") public ApiResponse<?> category(@RequestBody Category value) {
        return ApiResponse.ok(catalog.saveCategory(JobRecords.id(), 0, value));
    }
    @PatchMapping("/admin/categories/{id}") public ApiResponse<?> category(@PathVariable String id, @RequestBody Edit<Category> edit) {
        return ApiResponse.ok(catalog.saveCategory(id, edit.baseRevision(), edit.value()));
    }
    @DeleteMapping("/admin/categories/{id}") public ApiResponse<?> deleteCategory(@PathVariable String id, @RequestParam long revision) {
        catalog.deleteCategory(id, revision); return ApiResponse.ok(null);
    }
    @GetMapping({"/profiles", "/recruitments"}) public ApiResponse<?> list(jakarta.servlet.http.HttpServletRequest request,
            @RequestParam(defaultValue="") String keyword, @RequestParam(defaultValue="") String categoryId,
            @RequestParam(defaultValue="") String directionId, @RequestParam(defaultValue="") String city,
            @RequestParam(defaultValue="") String education, @RequestParam(defaultValue="") String employmentType,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(catalog.list(kind(request.getRequestURI()), keyword, categoryId, directionId, city, education, employmentType, false, page, size));
    }
    @GetMapping({"/profiles/{id}", "/recruitments/{id}"}) public ApiResponse<?> detail(@PathVariable String id, jakarta.servlet.http.HttpServletRequest request) {
        return ApiResponse.ok(catalog.publicOne(kind(request.getRequestURI()), id));
    }
    @GetMapping({"/admin/profiles", "/admin/recruitments"}) public ApiResponse<?> adminList(jakarta.servlet.http.HttpServletRequest request,
            @RequestParam(defaultValue="") String keyword, @RequestParam(defaultValue="") String categoryId,
            @RequestParam(defaultValue="") String directionId, @RequestParam(defaultValue="") String city,
            @RequestParam(defaultValue="") String education, @RequestParam(defaultValue="") String employmentType,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(catalog.list(kind(request.getRequestURI()), keyword, categoryId, directionId, city, education, employmentType, true, page, size));
    }
    @PostMapping({"/admin/profiles", "/admin/recruitments"}) public ApiResponse<?> createPosting(jakarta.servlet.http.HttpServletRequest request, @RequestBody Posting posting) {
        return ApiResponse.ok(catalog.save(kind(request.getRequestURI()), JobRecords.id(), 0, posting));
    }
    @PatchMapping({"/admin/profiles/{id}", "/admin/recruitments/{id}"}) public ApiResponse<?> editPosting(@PathVariable String id,
            jakarta.servlet.http.HttpServletRequest request, @RequestBody Edit<Posting> edit) {
        return ApiResponse.ok(catalog.save(kind(request.getRequestURI()), id, edit.baseRevision(), edit.value()));
    }
    @DeleteMapping({"/admin/profiles/{id}", "/admin/recruitments/{id}"}) public ApiResponse<?> archive(@PathVariable String id,
            jakarta.servlet.http.HttpServletRequest request, @RequestParam long revision) {
        return ApiResponse.ok(catalog.archive(kind(request.getRequestURI()), id, revision));
    }
    @GetMapping("/jd-analyses") public ApiResponse<?> listJds() { return ApiResponse.ok(jobs.listJdAnalyses()); }
    @PostMapping("/jd-analyses") public ApiResponse<?> createJd(@RequestBody TextInput input) { return ApiResponse.ok(jd.create(input.rawText())); }
    @GetMapping("/jd-analyses/{id}") public ApiResponse<?> getJd(@PathVariable String id) { return ApiResponse.ok(jd.get(id)); }
    @PostMapping("/jd-analyses/{id}/parse") public ApiResponse<?> parseJd(@PathVariable String id, @RequestBody Revision revision) { return ApiResponse.ok(jd.parse(id, revision.baseRevision())); }
    @PostMapping("/jd-analyses/{id}/confirm") public ApiResponse<?> confirmJd(@PathVariable String id, @RequestBody Edit<Posting> edit) { return ApiResponse.ok(jd.confirm(id, edit.baseRevision(), edit.value())); }
    @GetMapping("/target-snapshots") public ApiResponse<?> listSnapshots() { return ApiResponse.ok(jobs.listSnapshots()); }
    @PostMapping("/target-snapshots") public ApiResponse<?> select(@RequestBody Selection input) { return ApiResponse.ok(jobs.select(input.sourceType(), input.sourceId(), input.sourceRevision())); }
    @GetMapping("/target-snapshots/{id}") public ApiResponse<?> snapshot(@PathVariable String id) { return ApiResponse.ok(jobs.snapshot(id)); }
    @GetMapping("/target-snapshots/{id}/details") public ApiResponse<?> targetDetails(@PathVariable String id) { return ApiResponse.ok(jobs.getTargetDetails(id)); }
    @GetMapping("/target-snapshots/{id}/materials")
    public ApiResponse<?> materials(@PathVariable String id, @RequestParam String profileRevision) {
        return ApiResponse.ok(jobs.materialEvidence(id, profileRevision));
    }
    @GetMapping("/profile-revision") public ApiResponse<?> profileRevision() { return ApiResponse.ok(Map.of("revision", jobs.profileRevision())); }
    @GetMapping("/profile-readiness") public ApiResponse<?> profileReadiness() { return ApiResponse.ok(jobs.profileReadiness()); }
    @PostMapping("/matches") public ApiResponse<?> match(@RequestBody MatchInput input) { return ApiResponse.ok(jobs.match(input.snapshotId(), input.expectedProfileRevision())); }
    @GetMapping("/matches/latest") public ApiResponse<?> latest(@RequestParam String sourceType, @RequestParam String sourceId) { return ApiResponse.ok(jobs.latest(sourceType, sourceId)); }
    @PostMapping({"/recommendations", "/recruitment-recommendations"}) public ApiResponse<?> recommend(jakarta.servlet.http.HttpServletRequest request,
            @RequestBody RecommendationInput input) {
        return ApiResponse.ok(recommendations.recommend(request.getRequestURI().contains("recruitment") ? Kind.RECRUITMENT : Kind.PROFILE,
                input.expectedProfileRevision(), input.city(), input.directionId(), input.keyword(), input.categoryId(), input.education(),
                Boolean.TRUE.equals(input.includeAlternatives())));
    }
    @PostMapping("/admin/collection-runs") public ApiResponse<?> collect() { return ApiResponse.ok(recruitment.collect()); }
    @GetMapping("/admin/collection-runs") public ApiResponse<?> runs() { return ApiResponse.ok(recruitment.runs()); }
    private Kind kind(String uri) { return uri.contains("recruitments") ? Kind.RECRUITMENT : Kind.PROFILE; }
}
