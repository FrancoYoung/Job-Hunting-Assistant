package com.jobassistant.modules.jobs;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.domain.CampusCollectionModels.*;
import com.jobassistant.modules.jobs.integration.*;
import com.jobassistant.modules.jobs.repository.*;
import com.jobassistant.modules.jobs.service.*;
import com.jobassistant.modules.jobs.web.*;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CampusCollectionTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final AccountApi accounts = mock(AccountApi.class);
    private final CampusJobsSource source = mock(CampusJobsSource.class);
    private JobRecords records;
    private CatalogService catalog;
    private CampusJobImporter importer;
    private CampusCollectionService service;
    private MockMvc mvc;
    @BeforeEach void setup() {
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser("test-admin", "测试管理员", "ADMIN")));
        var access = new JobsAccess(accounts); records = new JobRecords(new LocalJobsStore(), mapper);
        catalog = new CatalogService(records, access); importer = new CampusJobImporter(records, catalog);
        when(source.sources()).thenReturn(List.of(new CampusJobsSource.Source("TME_CAMPUS", "腾讯音乐", "国内实习／校招", "https://join.tencentmusic.com"),
                new CampusJobsSource.Source("NETEASE_INTERNS", "网易", "国内实习", "https://hr.163.com"),
                new CampusJobsSource.Source("LENOVO_CAMPUS", "联想", "国内校招", "https://talent.lenovo.com.cn")));
        service = new CampusCollectionService(source, importer, records, access, "");
        mvc = MockMvcBuilders.standaloneSetup(new CampusCollectionController(service)).setControllerAdvice(new JobsErrorHandler()).build();
    }
    @AfterEach void close() { service.close(); }
    private CampusJobsSource.Vacancy vacancy(String id) {
        return new CampusJobsSource.Vacancy(id, "Java开发实习生（测试夹具）", "网易", "编写软件", "Java 或 Python\nSQL 优先\n沟通能力",
                List.of("杭州"), "实习生", "2026-10-28", "https://hr.163.com/job-detail.html?id=" + id);
    }
    private Resource<Batch> await(String id) throws Exception {
        long end = System.nanoTime() + 3_000_000_000L;
        while (System.nanoTime() < end) {
            var result = records.get(Kind.PUBLIC_COLLECTION, id, Batch.class);
            if (!result.value().status().equals("RUNNING")) return result;
            Thread.sleep(10);
        }
        throw new AssertionError("collection did not finish");
    }
    @Test void parserRejectsSocialOverseasAndUnpublishedJobs() {
        var n = mapper.readTree("{\"id\":123,\"name\":\"Java实习\",\"workType\":\"0\",\"workPlaceNameList\":[\"杭州市\"]}");
        assertThat(OfficialCampusJobsSource.parseNetease(n)).isNull();
        var overseas = mapper.readTree("{\"id\":123,\"workType\":\"1\",\"workPlaceNameList\":[\"杭州市\",\"东京\"]}");
        assertThat(OfficialCampusJobsSource.parseNetease(overseas)).isNull();
        for (String flags : List.of("\"projectType\":2,\"publishFlag\":1,\"activateFlag\":1", "\"projectType\":1,\"publishFlag\":0,\"activateFlag\":1", "\"projectType\":1,\"publishFlag\":1,\"activateFlag\":0")) {
            var l = mapper.readTree("{\"id\":123,\"workPlace\":\"1\"," + flags + "}");
            assertThat(OfficialCampusJobsSource.parseLenovo(l, Map.of("1", "北京"))).isNull();
        }
    }
    @Test void parsersPreserveActualScopeAndUnknownDate() {
        var l = mapper.readTree("{\"id\":123,\"jobName\":\"软件开发\",\"projectType\":1,\"publishFlag\":1,\"activateFlag\":1,\"workPlace\":\"1,6\",\"jobRequirement\":\"<p>Java</p>\"}");
        var v = OfficialCampusJobsSource.parseLenovo(l, Map.of("1", "北京", "6", "天津"));
        assertThat(v.cities()).containsExactly("北京", "天津"); assertThat(v.publishedDate()).isEmpty(); assertThat(v.requirements()).isEqualTo("Java");
        assertThat(OfficialCampusJobsSource.parseLenovo(l, Map.of("1", "北京"))).isNull();
        var t = mapper.readTree("{\"id\":123,\"job_type\":30,\"name\":\"实习生\",\"date\":\"2024-08-05\"}");
        var tme = OfficialCampusJobsSource.parseTme(t, List.of("深圳市", "北京市"));
        assertThat(tme.employmentType()).isEqualTo("日常实习生"); assertThat(tme.publishedDate()).isEqualTo("2024-08-05");
    }
    @Test void normalizationDoesNotInventRequirementsOrMisclassifyHardware() {
        assertThat(CampusJobNormalizer.role("硬件开发工程师")).isNull();
        assertThat(CampusJobNormalizer.role("天线开发工程师")).isNull();
        assertThat(CampusJobNormalizer.role("逻辑技术开发工程师")).isNull();
        assertThat(CampusJobNormalizer.requirements("熟悉C++语言")).hasSize(1);
        assertThat(CampusJobNormalizer.requirements("未披露要求")).isEmpty();
        var reqs = CampusJobNormalizer.requirements("Java 或 Python\nSQL 优先");
        assertThat(reqs).hasSize(2);
        assertThat(reqs.get(0).group()).isEqualTo(com.jobassistant.modules.jobs.domain.Requirement.Group.CORE);
        assertThat(reqs.get(1).group()).isEqualTo(com.jobassistant.modules.jobs.domain.Requirement.Group.BONUS);
        var role = CampusJobNormalizer.role(vacancy("123").title());
        var p = CampusJobNormalizer.posting("NETEASE_INTERNS", vacancy("123"), role, "category", "direction", Instant.now());
        assertThat(p.validUntil()).isEqualTo(CampusJobNormalizer.DEFAULT_VALID_UNTIL); assertThat(p.conditions().grade()).isEmpty();
        assertThat(p.rawJd()).contains("摘要", "官方原文").doesNotContain("编写软件");
    }
    @Test void upsertCreatesPublicRealReferenceAndRefreshesWithoutDuplicates() {
        assertThat(importer.upsert("NETEASE_INTERNS", vacancy("123"))).isEqualTo("CREATED");
        assertThat(importer.upsert("NETEASE_INTERNS", vacancy("123"))).isEqualTo("UPDATED");
        assertThat(records.list(Kind.RECRUITMENT, Posting.class)).hasSize(1);
        var job = catalog.publicOne(Kind.RECRUITMENT, "public-netease-job-123");
        assertThat(job.revision()).isEqualTo(2); assertThat(job.value().status()).isEqualTo("ACTIVE");
        assertThat(job.value().sourceEvidence().provider()).isEqualTo("NETEASE_INTERNS");
        assertThat(catalog.list(Kind.RECRUITMENT, "网易", "", "", "杭州", false, 1, 20).total()).isEqualTo(1);
    }
    @Test void manualEditAndArchiveSurviveSubsequentCollection() {
        importer.upsert("NETEASE_INTERNS", vacancy("123"));
        var job = records.get(Kind.RECRUITMENT, "public-netease-job-123", Posting.class);
        catalog.archive(Kind.RECRUITMENT, job.id(), job.revision());
        assertThat(importer.upsert("NETEASE_INTERNS", vacancy("123"))).isEqualTo("PRESERVED");
        assertThat(records.get(Kind.RECRUITMENT, job.id(), Posting.class).value().status()).isEqualTo("ARCHIVED");
        importer.upsert("NETEASE_INTERNS", vacancy("124"));
        var second = records.get(Kind.RECRUITMENT, "public-netease-job-124", Posting.class);
        catalog.save(Kind.RECRUITMENT, second.id(), second.revision(), second.value());
        assertThat(importer.upsert("NETEASE_INTERNS", vacancy("124"))).isEqualTo("PRESERVED");
    }
    @Test void absentOwnershipMarkerCannotOverwriteExistingRecord() {
        importer.upsert("NETEASE_INTERNS", vacancy("123"));
        records.store().delete(Kind.IMPORT, "import-public-netease-job-123", 1);
        assertThat(importer.upsert("NETEASE_INTERNS", vacancy("123"))).isEqualTo("PRESERVED");
    }
    @Test void stricterMappingWithdrawsOnlyUntouchedManagedRecordsForReview() {
        importer.upsert("NETEASE_INTERNS", vacancy("123"));
        var v = vacancy("123");
        var hardware = new CampusJobsSource.Vacancy(v.id(), "天线开发工程师", v.company(), v.duties(), v.requirements(), v.cities(), v.employmentType(), v.publishedDate(), v.url());
        assertThat(importer.upsert("NETEASE_INTERNS", hardware)).isEqualTo("UPDATED");
        assertThat(records.get(Kind.RECRUITMENT, "public-netease-job-123", Posting.class).value().status()).isEqualTo("DRAFT");
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "", false, 1, 20).total()).isZero();
        assertThat(importer.upsert("NETEASE_INTERNS", hardware)).isEqualTo("SKIPPED");
    }
    @Test void forgedOfficialHostIsRejected() {
        var v = vacancy("123");
        var fake = new CampusJobsSource.Vacancy(v.id(), v.title(), v.company(), v.duties(), v.requirements(), v.cities(), v.employmentType(), "", "https://hr.163.com.attacker.invalid/job-detail.html?id=123");
        assertThatThrownBy(() -> importer.upsert("NETEASE_INTERNS", fake)).isInstanceOf(JobsException.class);
        assertThat(records.list(Kind.RECRUITMENT, Posting.class)).isEmpty();
    }
    @Test void historicalCollectionJsonDefaultsMissingFailureCountsToZero() {
        records.store().save(Kind.PUBLIC_COLLECTION, "legacy", "PUBLIC", 0, """
                {"status":"SUCCEEDED","startedAt":"2026-10-28T12:19:41Z","finishedAt":"2026-10-28T12:20:12Z",
                 "results":[{"source":"TME_CAMPUS","status":"SUCCEEDED","scanned":128,"received":124,"created":0,
                             "updated":83,"preserved":0,"skipped":41,"bounded":false,"errorCode":""}]}
                """);
        var result = service.runs().getFirst().value().results().getFirst();
        assertThat(result.updated()).isEqualTo(83);
        assertThat(result.skipped()).isEqualTo(41);
        assertThat(result.failedDetails()).isZero();
        assertThat(result.failedPages()).isZero();
    }
    @Test void failedFirstPageIsNotASuccessfulEmptyCollection() throws Exception {
        when(source.fetch("LENOVO_CAMPUS")).thenReturn(new CampusJobsSource.Fetch(
                List.of(), 0, false, 0, 1, "JOBS_SOURCE_HTTP_503"));
        var batch = await(service.start(List.of("LENOVO_CAMPUS")).id()).value();
        assertThat(batch.status()).isEqualTo("FAILED");
        var result = batch.results().getFirst();
        assertThat(result.status()).isEqualTo("FAILED");
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_HTTP_503");
        assertThat(result.failedPages()).isEqualTo(1);
        assertThat(result.failedDetails()).isZero();
        assertThat(result.skipped()).isZero();
        assertThat(records.list(Kind.RECRUITMENT, Posting.class)).isEmpty();
    }
    @Test void partialFetchImportsValidDetailsAndKeepsSourceErrorSeparateFromSkippedItems() throws Exception {
        var valid = new CampusJobsSource.Vacancy("123", "Java开发实习生", "腾讯音乐", "", "Java",
                List.of("深圳"), "实习生", "", "https://join.tencentmusic.com/campus/post-details/?id=123");
        var invalid = new CampusJobsSource.Vacancy("124", valid.title(), valid.company(), "", valid.requirements(),
                valid.cities(), valid.employmentType(), "", "https://example.invalid/job/124");
        when(source.fetch("TME_CAMPUS")).thenReturn(new CampusJobsSource.Fetch(
                List.of(valid, invalid), 5, true, 3, 1, "JOBS_SOURCE_UNAVAILABLE"));
        var batch = await(service.start(List.of("TME_CAMPUS")).id()).value();
        assertThat(batch.status()).isEqualTo("PARTIAL");
        var result = batch.results().getFirst();
        assertThat(result.status()).isEqualTo("PARTIAL");
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_UNAVAILABLE");
        assertThat(result.scanned()).isEqualTo(5);
        assertThat(result.received()).isEqualTo(2);
        assertThat(result.failedDetails()).isEqualTo(3);
        assertThat(result.failedPages()).isEqualTo(1);
        assertThat(result.bounded()).isTrue();
        assertThat(result.created()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(records.list(Kind.RECRUITMENT, Posting.class)).extracting(Resource::id)
                .containsExactly("public-tme-job-123");
    }
    @Test void aFailedPageStillCountsAsPartialWhenOtherVacanciesWereFilteredByBusinessRules() throws Exception {
        var v = vacancy("123");
        var hardware = new CampusJobsSource.Vacancy(v.id(), "硬件开发工程师", v.company(), v.duties(),
                v.requirements(), v.cities(), v.employmentType(), v.publishedDate(), v.url());
        when(source.fetch("NETEASE_INTERNS")).thenReturn(new CampusJobsSource.Fetch(
                List.of(hardware), 1, false, 0, 1, "JOBS_SOURCE_SCHEMA_CHANGED"));
        var batch = await(service.start(List.of("NETEASE_INTERNS")).id()).value();
        var result = batch.results().getFirst();
        assertThat(result.status()).isEqualTo("PARTIAL");
        assertThat(result.received()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.created()).isZero();
    }
    @Test void emptySourceWithoutFailedRequestsRemainsSuccessful() throws Exception {
        when(source.fetch("LENOVO_CAMPUS")).thenReturn(new CampusJobsSource.Fetch(List.of(), 0, false));
        var batch = await(service.start(List.of("LENOVO_CAMPUS")).id()).value();
        assertThat(batch.status()).isEqualTo("SUCCEEDED");
        var result = batch.results().getFirst();
        assertThat(result.received()).isZero();
        assertThat(result.errorCode()).isEmpty();
        assertThat(result.failedPages()).isZero();
        assertThat(result.failedDetails()).isZero();
    }
    @Test void failedSourceDoesNotPreventOtherSourceAndTaskHasAccurateCounts() throws Exception {
        when(source.fetch("NETEASE_INTERNS")).thenReturn(new CampusJobsSource.Fetch(List.of(vacancy("123"), vacancy("123")), 15, true));
        when(source.fetch("LENOVO_CAMPUS")).thenThrow(new JobsException(502, "JOBS_SOURCE_UNAVAILABLE", "test unavailable"));
        var started = service.start(List.of("NETEASE_INTERNS", "LENOVO_CAMPUS"));
        var finished = await(started.id()).value(); assertThat(finished.status()).isEqualTo("PARTIAL");
        assertThat(finished.results().get(0).created()).isEqualTo(1); assertThat(finished.results().get(0).skipped()).isEqualTo(1);
        assertThat(finished.results().get(0).bounded()).isTrue(); assertThat(finished.results().get(1).status()).isEqualTo("FAILED");
        assertThatThrownBy(() -> service.start(List.of("NETEASE_INTERNS"))).isInstanceOf(JobsException.class).extracting("code").isEqualTo("JOBS_COLLECTION_RATE_LIMIT");
    }
    @Test void cannotLaunchConcurrentTaskAndWorkersDoNotUseRequestIdentity() throws Exception {
        var latch = new CountDownLatch(1);
        when(source.fetch("NETEASE_INTERNS")).thenAnswer(call -> { latch.await(); return new CampusJobsSource.Fetch(List.of(vacancy("123")), 1, false); });
        var run = service.start(List.of("NETEASE_INTERNS"));
        assertThatThrownBy(() -> service.start(List.of("LENOVO_CAMPUS"))).isInstanceOf(JobsException.class).extracting("code").isEqualTo("JOBS_COLLECTION_RUNNING");
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser("student", "学生", "STUDENT")));
        latch.countDown(); assertThat(await(run.id()).value().status()).isEqualTo("SUCCEEDED");
    }
    @Test void restartClosesInterruptedRunsWithoutClaimingSuccess() {
        var batch = new Batch("RUNNING", Instant.now().minusSeconds(300), null, List.of(new Result("NETEASE_INTERNS", "RUNNING", 0, 0, 0, 0, 0, 0, false, "")));
        records.save(Kind.PUBLIC_COLLECTION, "interrupted-test", "PUBLIC", 0, batch, Batch.class);
        service.ready(); var recovered = service.runs().getFirst().value();
        assertThat(recovered.status()).isEqualTo("FAILED"); assertThat(recovered.results().getFirst().errorCode()).isEqualTo("JOBS_COLLECTION_INTERRUPTED");
    }
    @Test void studentCannotReadOrStartCollectionAndSourcesAreAllowlisted() throws Exception {
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser("student", "学生", "STUDENT")));
        mvc.perform(get("/api/jobs/admin/public-collection/sources")).andExpect(status().isForbidden());
        mvc.perform(get("/api/jobs/admin/public-collection/runs")).andExpect(status().isForbidden());
        mvc.perform(post("/api/jobs/admin/public-collection/runs").contentType("application/json").content("{\"sources\":[\"NETEASE_INTERNS\"]}")).andExpect(status().isForbidden());
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser("admin", "管理员", "ADMIN")));
        mvc.perform(post("/api/jobs/admin/public-collection/runs").contentType("application/json").content("{\"sources\":[\"https://localhost/private\"]}")).andExpect(status().isBadRequest());
        verify(source, never()).fetch(anyString());
    }
    @Test void optionalLiveSourceVerification() {
        Assumptions.assumeTrue(Boolean.getBoolean("jobs.live.sources"));
        var live = new OfficialCampusJobsSource(mapper);
        for (var provider : live.sources()) {
            var data = live.fetch(provider.id());
            // A valid empty list is possible between campus recruiting seasons.
            assertThat(data.errorCode()).as(provider.id()).isEmpty();
            assertThat(data.failedDetails() + data.failedPages()).as(provider.id()).isZero();
            assertThat(data.scanned()).as(provider.id()).isGreaterThanOrEqualTo(data.vacancies().size());
            if (data.scanned() > 0) assertThat(data.vacancies()).as(provider.id()).isNotEmpty();
            System.out.println("LIVE " + provider.id() + " scanned=" + data.scanned() + " received=" + data.vacancies().size());
        }
    }
}
