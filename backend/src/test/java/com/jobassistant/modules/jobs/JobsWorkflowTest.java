package com.jobassistant.modules.jobs;

import com.jobassistant.modules.jobs.domain.*;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import com.jobassistant.modules.jobs.integration.*;
import com.jobassistant.modules.jobs.repository.*;
import com.jobassistant.modules.jobs.service.*;
import com.jobassistant.modules.jobs.web.*;
import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.profile.api.*;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class JobsWorkflowTest {
    private final AccountApi accounts = mock(AccountApi.class);
    private final ProfileApi profiles = mock(ProfileApi.class);
    private final JobsAiClient ai = mock(JobsAiClient.class);
    private final EvidenceNormalizer normalizer = mock(EvidenceNormalizer.class);
    private final RecruitmentSource source = mock(RecruitmentSource.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private LocalJobsStore store;
    private JobRecords records;
    private JobsAccess access;
    private CatalogService catalog;
    private JdParserService jd;
    private JobsService jobs;
    private RecruitmentService recruitment;
    private CatalogSeedService seeds;
    private RecommendationService recommendations;
    private MockMvc mvc;

    @BeforeEach void setup() {
        when(accounts.currentUser()).thenReturn(new CurrentUser("admin", "admin", "ADMIN"));
        when(accounts.currentActor()).thenAnswer(ignored -> CurrentActor.forUser(accounts.currentUser()));
        when(ai.version()).thenReturn("ai-test-v1");
        when(source.name()).thenReturn("test-source");
        store = new LocalJobsStore(); records = new JobRecords(store, mapper); access = new JobsAccess(accounts);
        catalog = new CatalogService(records, access); jd = new JdParserService(records, access, ai, mapper, catalog);
        jobs = new JobsService(records, access, catalog, jd, profiles, normalizer, new MatchingService());
        recruitment = new RecruitmentService(source, records, access, catalog); seeds = new CatalogSeedService(catalog, records, access);
        recommendations = new RecommendationService(records, access, profiles, normalizer, new MatchingService(), catalog);
        mvc = MockMvcBuilders.standaloneSetup(new JobsBusinessController(catalog, jobs, jd, recruitment, recommendations, records, ai, source, seeds))
                .setControllerAdvice(new JobsErrorHandler()).build();
    }
    private Requirement requirement() { return new Requirement("java", "java", "Java 使用", Requirement.Group.CORE, 1, null, "Java 使用经验", "学习 Java"); }
    private Posting posting(String status) {
        return new Posting("Java 实习", "category", "direction", "示例公司（测试）", "接口开发", "要求有 Java 使用经验", List.of(requirement()),
                new Conditions("上海", "本科在读", "大三"), status, "MANUAL", "https://example.com/jobs/1", "", Instant.now().plusSeconds(3600));
    }
    private Resource<Posting> direction() {
        catalog.saveCategory("category", 0, new Category("开发", ""));
        return catalog.save(Kind.PROFILE, "direction", 0, posting("PUBLISHED"));
    }
    private void student(String id) { when(accounts.currentUser()).thenReturn(new CurrentUser(id, id, "STUDENT")); }
    private void profile(String owner, String revision) {
        var profile = new ProfileSnapshot(owner + "-profile", revision, List.of(new ProfileSnapshot.Fact("f1", "project", "我有 Java 使用经验", true)));
        when(profiles.getConfirmedSnapshot(owner)).thenReturn(profile);
        when(normalizer.normalize(eq(profile), anyList())).thenReturn(new EvidenceBatch(profile.profileId(), revision, "test-v1",
                List.of(new EvidenceBatch.SkillEvidence("java", "f1", "我有 Java 使用经验", null, false))));
    }

    @Test void categoriesRejectDuplicatesCyclesReferencesAndStaleWrites() {
        var root = catalog.saveCategory("category", 0, new Category("开发", ""));
        assertThatThrownBy(() -> catalog.saveCategory("other", 0, new Category("开发", ""))).isInstanceOf(JobsException.class);
        catalog.saveCategory("child", 0, new Category("后端", "category"));
        assertThatThrownBy(() -> catalog.saveCategory("category", root.revision(), new Category("开发", "child"))).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> catalog.deleteCategory("category", 1)).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> catalog.saveCategory("child", 0, new Category("后端2", "category"))).isInstanceOf(JobsException.class);
        catalog.deleteCategory("child", 1); catalog.deleteCategory("category", 1);
        assertThat(catalog.categories()).isEmpty();
    }
    @Test void recruitmentEducationFilteringIsAppliedBeforePagingAndRecommendation() throws Exception {
        direction();
        catalog.save(Kind.RECRUITMENT, "bachelor", 0, posting("ACTIVE"));
        var p = posting("ACTIVE");
        var doctoral = new Posting("研发工程师", p.categoryId(), p.directionId(), p.company(), p.responsibilities(), p.rawJd(), p.requirements(),
                new Conditions("上海", "博士", ""), "ACTIVE", p.source(), p.sourceUrl(), "doctoral", p.validUntil());
        catalog.save(Kind.RECRUITMENT, "doctor", 0, doctoral);
        mvc.perform(get("/api/jobs/recruitments").param("education", "博士").param("page", "1").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].id").value("doctor"));
        student("alice"); profile("alice", "v1");
        var recommended = recommendations.recommend(Kind.RECRUITMENT, "v1", "上海", "", "", "", "本科");
        assertThat(recommended).hasSize(1); assertThat(recommended.getFirst().posting().id()).isEqualTo("bachelor");
        assertThat(recommended.getFirst().conditions()).filteredOn(c -> c.field().equals("学历")).allSatisfy(c -> assertThat(c.status()).isEqualTo("UNKNOWN"));
    }
    @Test void recruitmentDetailReturnsFullSourceAndRejectsDraftOrArchivedRecords() throws Exception {
        direction(); catalog.save(Kind.RECRUITMENT, "visible", 0, posting("ACTIVE"));
        catalog.save(Kind.RECRUITMENT, "draft-job", 0, posting("DRAFT"));
        mvc.perform(get("/api/jobs/recruitments/visible")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value.rawJd").value("要求有 Java 使用经验"))
                .andExpect(jsonPath("$.data.value.conditions.education").value("本科在读"));
        mvc.perform(get("/api/jobs/recruitments/draft-job")).andExpect(status().isNotFound());
        catalog.archive(Kind.RECRUITMENT, "visible", 1);
        mvc.perform(get("/api/jobs/recruitments/visible")).andExpect(status().isNotFound());
        mvc.perform(get("/api/jobs/recruitments/unknown")).andExpect(status().isNotFound());
    }

    @Test void marketHomeSummarizesOnlyCurrentlyVisiblePublicJobsAcrossCompanies() throws Exception {
        direction();
        var job = posting("ACTIVE");
        for (int i = 0; i < 9; i++) records.save(Kind.RECRUITMENT, "a" + i, "PUBLIC", 0, job, Posting.class);
        var second = new Posting("工程实习", "category", "direction", "乙企业", "", "raw-jd",
                List.of(requirement()), new Conditions("杭州市、杭州、上海", "", ""), "ACTIVE", "manual", "", "", job.validUntil());
        records.save(Kind.RECRUITMENT, "second", "PUBLIC", 0, second, Posting.class);
        records.save(Kind.RECRUITMENT, "private", "USER:alice", 0, job, Posting.class);
        records.save(Kind.RECRUITMENT, "hidden", "PUBLIC", 0, CatalogService.withStatus(job, "DRAFT"), Posting.class);
        var stale = new Posting("待复核", "category", "direction", "来源公司", "", "", job.requirements(), job.conditions(),
                "ACTIVE", "test", "", "", null, new SourceEvidence("test", Instant.EPOCH, "", "", List.of("南京"), Instant.EPOCH, ""));
        records.save(Kind.RECRUITMENT, "recheck", "PUBLIC", 0, stale, Posting.class);
        mvc.perform(get("/api/jobs/market-home")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalJobs").value(10))
                .andExpect(jsonPath("$.data.totalCompanies").value(2))
                .andExpect(jsonPath("$.data.cities.length()").value(2))
                .andExpect(jsonPath("$.data.companies[0].jobCount").value(9))
                .andExpect(jsonPath("$.data.categories[0].jobCount").value(10))
                .andExpect(jsonPath("$.data.jobs.length()").value(6))
                .andExpect(jsonPath("$.data.jobs[1].id").value("second"))
                .andExpect(jsonPath("$.data.jobs[1].cities[0]").value("杭州"))
                .andExpect(jsonPath("$.data.jobs[1].employmentType").value(""))
                .andExpect(jsonPath("$.data.jobs[1].rawJd").doesNotExist());
    }

    @Test void studentCannotMutateAdminResourcesEvenWithoutSecurityFilter() {
        student("alice");
        assertThatThrownBy(() -> catalog.saveCategory("c", 0, new Category("开发", "")))
                .isInstanceOfSatisfying(JobsException.class, e -> assertThat(e.status()).isEqualTo(403));
        assertThatThrownBy(() -> recruitment.collect()).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> seeds.seed()).isInstanceOf(JobsException.class);
    }

    @Test void snapshotsAreIdempotentImmutableAndPrivate() {
        direction(); student("alice");
        var first = jobs.select("CATALOG", "direction", 1);
        assertThat(jobs.select("CATALOG", "direction", 1).id()).isEqualTo(first.id());
        when(accounts.currentUser()).thenReturn(new CurrentUser("admin", "admin", "ADMIN"));
        catalog.archive(Kind.PROFILE, "direction", 1);
        student("alice");
        assertThat(jobs.getTarget(first.id()).title()).isEqualTo("Java 实习");
        assertThat(jobs.snapshot(first.id()).value().target().status()).isEqualTo("PUBLISHED");
        student("bob");
        assertThatThrownBy(() -> jobs.getTarget(first.id())).isInstanceOfSatisfying(JobsException.class, e -> assertThat(e.status()).isEqualTo(404));
    }

    @Test void staleSelectionAndExpiredJobsCannotBecomeNewTargets() {
        direction(); var p = catalog.save(Kind.RECRUITMENT, "job", 0, posting("ACTIVE"));
        assertThatThrownBy(() -> jobs.select("RECRUITMENT", "job", 9)).isInstanceOf(JobsException.class);
        var old = p.value();
        var expired = new Posting(old.title(), old.categoryId(), old.directionId(), old.company(), old.responsibilities(), old.rawJd(), old.requirements(), old.conditions(), "ACTIVE", old.source(), old.sourceUrl(), old.sourceKey(), Instant.now().minusSeconds(1));
        records.save(Kind.RECRUITMENT, "job", "PUBLIC", 1, expired, Posting.class);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "", false, 1, 20).total()).isZero();
        assertThat(catalog.publicOne(Kind.RECRUITMENT, "job").value().status()).isEqualTo("EXPIRED");
        assertThatThrownBy(() -> jobs.select("RECRUITMENT", "job", 2)).isInstanceOf(JobsException.class);
    }

    @Test void jdFailurePreservesRawTextAndManualConfirmationWorks() {
        student("alice");
        String raw = "岗位要求：Java 使用经验，学历未说明。";
        var draft = jd.create(raw);
        when(ai.extract(anyString(), any())).thenThrow(new JobsException(503, "JOBS_AI_NOT_CONFIGURED", "未配置"));
        var failed = jd.parse(draft.id(), draft.revision());
        assertThat(failed.value().status()).isEqualTo("FAILED");
        assertThat(failed.value().rawText()).isEqualTo(raw);
        var candidate = new Posting("Java", "", "", "", "", raw, List.of(requirement()), new Conditions("", "", ""), "DRAFT", "JD", "", "", null);
        var confirmed = jd.confirm(failed.id(), failed.revision(), candidate);
        assertThat(confirmed.value().status()).isEqualTo("CONFIRMED");
        assertThat(jobs.select("JD", confirmed.id(), confirmed.revision()).value().target().rawJd()).isEqualTo(raw);
        student("bob"); assertThatThrownBy(() -> jd.get(draft.id())).isInstanceOf(JobsException.class);
    }

    @Test void jdRejectsUnattributedRequirementsAndStaleConfirmation() {
        student("alice"); var draft = jd.create("岗位要求：Java 使用经验，学历未说明。");
        var invalid = new Posting("Java", "", "", "", "", draft.value().rawText(),
                List.of(new Requirement("redis", "redis", "Redis", Requirement.Group.BONUS, 1, null, "Redis", "")),
                new Conditions("", "", ""), "DRAFT", "JD", "", "", null);
        assertThatThrownBy(() -> jd.confirm(draft.id(), 1, invalid)).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> jd.confirm(draft.id(), 9, draft.value().candidate())).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> jobs.select("JD", draft.id(), 1)).isInstanceOf(JobsException.class);
    }

    @Test void validAiJdOutputStillNeedsConfirmationAndKeepsUnknownFields() {
        student("alice"); var draft = jd.create("岗位要求：Java 使用经验，工作地点上海。");
        when(ai.extract(anyString(), any())).thenReturn(mapper.writeValueAsString(Map.of(
                "title", "Java 实习", "responsibilities", "", "requirements", List.of(requirement()),
                "conditions", new Conditions("上海", "", ""))));
        var parsed = jd.parse(draft.id(), 1);
        assertThat(parsed.value().status()).isEqualTo("NEEDS_CONFIRMATION");
        assertThat(parsed.value().candidate().conditions().education()).isEmpty();
        assertThatThrownBy(() -> jobs.select("JD", parsed.id(), parsed.revision())).isInstanceOf(JobsException.class);
    }

    @Test void aiJdResponsibilitiesArrayPreservesEachDuty() {
        var duties = List.of("参与订单服务的接口开发与维护。", "编写接口测试。");
        var draft = jd.create(String.join("\n", duties) + "\n岗位要求：Java 使用经验。");
        when(ai.extract(anyString(), any())).thenReturn(mapper.writeValueAsString(Map.of(
                "title", "Java 后端实习生", "responsibilities", duties, "requirements", List.of(requirement()),
                "conditions", new Conditions("", "", ""))));

        var parsed = jd.parse(draft.id(), draft.revision()).value();
        assertThat(parsed.status()).isEqualTo("NEEDS_CONFIRMATION");
        assertThat(parsed.candidate().responsibilities()).isEqualTo("参与订单服务的接口开发与维护。\n编写接口测试。");
        assertThat(parsed.candidate().requirements()).containsExactly(requirement());
    }

    @Test void aiJdRejectsNonTextResponsibilitiesInArray() {
        var draft = jd.create("参与订单服务的接口开发与维护。");
        when(ai.extract(anyString(), any())).thenReturn(mapper.writeValueAsString(Map.of(
                "title", "Java 后端实习生", "responsibilities", List.of("参与订单服务的接口开发与维护。", 4),
                "requirements", List.of(), "conditions", new Conditions("", "", ""))));

        var parsed = jd.parse(draft.id(), draft.revision()).value();
        assertThat(parsed.status()).isEqualTo("FAILED");
        assertThat(parsed.errorCode()).isEqualTo("JOBS_AI_INVALID_OUTPUT");
        assertThat(parsed.candidate()).isEqualTo(draft.value().candidate());
    }

    @Test void evidenceNormalizationAcceptsOnlyRequestedKeysAndEmptyFactsNeedNoAi() {
        var extractor = new EvidenceNormalizer(ai, mapper);
        var p = new ProfileSnapshot("p1", "v1", List.of(new ProfileSnapshot.Fact("f1", "skills", "我有 Java 使用经验", true)));
        when(ai.extract(anyString(), any())).thenReturn("{\"items\":[{\"key\":\"java\",\"factId\":\"f1\",\"quote\":\"我有 Java 使用经验\",\"level\":null,\"explicitlyAbsent\":false}]}");
        assertThat(extractor.normalize(p, List.of(requirement())).items()).hasSize(1);
        when(ai.extract(anyString(), any())).thenReturn("{\"items\":[{\"key\":\"redis\",\"factId\":\"f1\",\"quote\":\"我有 Java 使用经验\",\"level\":null,\"explicitlyAbsent\":false}]}");
        assertThatThrownBy(() -> extractor.normalize(p, List.of(requirement()))).isInstanceOf(JobsException.class);
        clearInvocations(ai);
        assertThat(extractor.normalize(new ProfileSnapshot("p", "v", List.of()), List.of(requirement())).items()).isEmpty();
        verify(ai, never()).extract(anyString(), any());
    }

    @Test void matchingReadsServerFactsAndKeepsReplayInputsAndLatestOnly() {
        direction(); student("alice"); profile("alice", "v1");
        var snapshot = jobs.select("CATALOG", "direction", 1);
        var first = jobs.match(snapshot.id(), "v1");
        var second = jobs.match(snapshot.id(), "v1");
        assertThat(second.id()).isEqualTo(first.id()); assertThat(second.revision()).isEqualTo(2);
        assertThat(second.value().result().score()).isEqualByComparingTo("100");
        assertThat(second.value().profile().facts()).hasSize(1);
        assertThat(jobs.latest("CATALOG", "direction").get("stale")).isEqualTo(false);
        profile("alice", "v2");
        assertThat(jobs.latest("CATALOG", "direction").get("stale")).isEqualTo(true);
        assertThatThrownBy(() -> jobs.match(snapshot.id(), "v1")).isInstanceOf(JobsException.class);
        verify(profiles, never()).getConfirmedSnapshot("bob");
    }

    @Test void profileChangedDuringAiCallDoesNotSaveResult() {
        direction(); student("alice"); profile("alice", "v1");
        var old = profiles.getConfirmedSnapshot("alice");
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(old, new ProfileSnapshot(old.profileId(), "v2", old.facts()));
        var snapshot = jobs.select("CATALOG", "direction", 1);
        assertThatThrownBy(() -> jobs.match(snapshot.id(), "v1")).isInstanceOf(JobsException.class);
        assertThat(store.list(Kind.MATCH)).isEmpty();
    }

    @Test void collectionDeduplicatesAndDoesNotPublishUnreviewedContent() {
        var vacancy = new RecruitmentSource.Vacancy("source1", "测试职位", "测试公司", "上海", "具有 Java 使用经验", "https://example.com/1");
        when(source.fetch()).thenReturn(List.of(vacancy, vacancy));
        var run = recruitment.collect().value();
        assertThat(run.status()).isEqualTo("SUCCEEDED"); assertThat(run.created()).isEqualTo(1); assertThat(run.skipped()).isEqualTo(1);
        assertThat(records.list(Kind.RECRUITMENT, Posting.class).getFirst().value().status()).isEqualTo("DRAFT");
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "", false, 1, 20).items()).isEmpty();
        assertThatThrownBy(() -> recruitment.collect()).isInstanceOfSatisfying(JobsException.class, e -> assertThat(e.status()).isEqualTo(429));
    }

    @Test void sourceFailureIsRecordedWithoutExpiringManualJobs() {
        direction(); catalog.save(Kind.RECRUITMENT, "manual", 0, posting("ACTIVE"));
        when(source.fetch()).thenThrow(new JobsException(503, "JOBS_SOURCE_NOT_CONFIGURED", "未配置"));
        var run = recruitment.collect().value();
        assertThat(run.status()).isEqualTo("FAILED"); assertThat(run.errorCode()).isEqualTo("JOBS_SOURCE_NOT_CONFIGURED");
        assertThat(catalog.publicOne(Kind.RECRUITMENT, "manual").value().status()).isEqualTo("ACTIVE");
    }

    @Test void recommendationsKeepEducationAndGradeUnknown() {
        direction(); student("alice"); profile("alice", "v1");
        var result = recommendations.recommend(Kind.PROFILE, "v1", "", "");
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().conditions()).filteredOn(c -> !c.field().equals("城市偏好"))
                .allSatisfy(c -> assertThat(c.status()).isEqualTo("UNKNOWN"));
        assertThat(recommendations.recommend(Kind.PROFILE, "v1", "北京", "")).isEmpty();
    }

    @Test void recommendationsPreserveKeywordAndCategoryFiltersForBothLists() throws Exception {
        direction();
        catalog.saveCategory("other", 0, new Category("其他", ""));
        var p = posting("PUBLISHED");
        catalog.save(Kind.PROFILE, "unrelated", 0, new Posting("Python 实习", "other", "", p.company(), p.responsibilities(), p.rawJd(),
                p.requirements(), p.conditions(), "PUBLISHED", p.source(), p.sourceUrl(), p.sourceKey(), p.validUntil()));
        catalog.save(Kind.RECRUITMENT, "java-job", 0, posting("ACTIVE"));
        student("alice"); profile("alice", "v1");
        assertThat(recommendations.recommend(Kind.PROFILE, "v1", "", "", "Java", "category"))
                .extracting(r -> r.posting().id()).containsExactly("direction");
        assertThat(recommendations.recommend(Kind.PROFILE, "v1", "", "", "Java", "other")).isEmpty();
        mvc.perform(post("/api/jobs/recommendations").contentType("application/json")
                .content("{\"expectedProfileRevision\":\"v1\",\"keyword\":\"Java\",\"categoryId\":\"other\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(post("/api/jobs/recruitment-recommendations").contentType("application/json")
                .content("{\"expectedProfileRevision\":\"v1\",\"keyword\":\"Python\",\"city\":\"上海\",\"directionId\":\"direction\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        // Existing clients that omit the added optional filters still work.
        mvc.perform(post("/api/jobs/recommendations").contentType("application/json")
                .content("{\"expectedProfileRevision\":\"v1\",\"city\":\"北京\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test void guestPreflightAndPrivateActionsDoNotReportAnExpiredLogin() throws Exception {
        doReturn(CurrentActor.forGuest(new CurrentGuest("guest-c-test", Instant.now().plusSeconds(3600)))).when(accounts).currentActor();
        mvc.perform(get("/api/jobs/profile-readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOGIN_REQUIRED"));
        mvc.perform(get("/api/jobs/profile-revision")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("JOBS_LOGIN_REQUIRED"));
        mvc.perform(post("/api/jobs/jd-analyses").contentType("application/json").content("{\"rawText\":\"岗位要求：Java 使用经验。\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("JOBS_LOGIN_REQUIRED"));
        verifyNoInteractions(profiles);
        assertThat(store.list(Kind.JD)).isEmpty();
    }

    @Test void preflightDistinguishesMissingServiceEmptyFactsAndUpstreamFailure() throws Exception {
        student("alice");
        when(profiles.getConfirmedSnapshot("alice")).thenThrow(new com.jobassistant.shared.error.ModuleNotReadyException("profile"));
        assertThat(jobs.profileReadiness().status()).isEqualTo("NOT_READY");
        mvc.perform(get("/api/jobs/profile-revision")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("JOBS_PROFILE_NOT_READY"));
        doReturn(new ProfileSnapshot("p", "v1", List.of(new ProfileSnapshot.Fact("f", "skills", "待确认经历", false)))).when(profiles).getConfirmedSnapshot("alice");
        assertThat(jobs.profileReadiness().status()).isEqualTo("EMPTY");
        profile("alice", "v1");
        assertThat(jobs.profileReadiness().status()).isEqualTo("READY");
        when(profiles.getConfirmedSnapshot("alice")).thenThrow(new IllegalStateException("upstream detail must stay private"));
        mvc.perform(get("/api/jobs/profile-readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UNAVAILABLE"));
    }

    @Test void confirmedJdCanUseTheSameMatchingFlowWithoutAiJdExtraction() {
        student("alice"); profile("alice", "v1");
        var draft = jd.create("岗位要求：Java 使用经验。");
        var p = draft.value().candidate();
        var confirmed = jd.confirm(draft.id(), draft.revision(), new Posting("Java 实习", "", "", "", "", p.rawJd(),
                List.of(requirement()), p.conditions(), "DRAFT", "JD", "", "", null));
        var snapshot = jobs.select("JD", confirmed.id(), confirmed.revision());
        assertThat(jobs.match(snapshot.id(), "v1").value().result().score()).isEqualByComparingTo("100");
        verify(ai, never()).extract(anyString(), any());
    }

    private Posting importedPosting(Instant retrieved, Instant reviewAfter) {
        var p = posting("ACTIVE");
        return new Posting(p.title(), p.categoryId(), p.directionId(), p.company(), p.responsibilities(), "公开信息整理摘要，非完整 JD",
                p.requirements(), new Conditions("深圳市、北京市", "本科", ""), p.status(), "腾讯音乐官方校园招聘",
                "https://join.tencentmusic.com/campus/post-details/?id=12186", "12186", null,
                new SourceEvidence("TME_CAMPUS", retrieved, "2024-08-05", "实习生", List.of("深圳市", "北京市"), reviewAfter, "a".repeat(64)));
    }

    @Test void verifiedUnknownDeadlinesStayUnknownAndSupportMultipleCities() {
        direction();
        var p = importedPosting(Instant.now(), Instant.now().plusSeconds(3600));
        catalog.save(Kind.RECRUITMENT, "imported", 0, p);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "北京", false, 1, 20).items()).hasSize(1);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "深圳市", false, 1, 20).items()).hasSize(1);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "上海", false, 1, 20).items()).isEmpty();
        var restored = catalog.publicOne(Kind.RECRUITMENT, "imported").value();
        assertThat(restored.validUntil()).isNull();
        assertThat(restored.sourceEvidence().publishedDate()).isEqualTo("2024-08-05");
        student("alice"); profile("alice", "v1");
        assertThat(recommendations.recommend(Kind.RECRUITMENT, "v1", "北京", "").getFirst().conditions().getFirst().status()).isEqualTo("MATCHED");
    }

    @Test void staleImportedListingsLeaveActiveResultsWithoutInventingADeadline() {
        direction();
        var stale = importedPosting(Instant.now().minusSeconds(8 * 86400L), Instant.now().minusSeconds(86400));
        // Replay an existing imported row, as if the clock passed its review time.
        records.save(Kind.RECRUITMENT, "stale", "PUBLIC", 0, stale, Posting.class);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "", false, 1, 20).items()).isEmpty();
        var detail = catalog.publicOne(Kind.RECRUITMENT, "stale").value();
        assertThat(detail.status()).isEqualTo("RECHECK");
        assertThat(detail.validUntil()).isNull();
        assertThat(detail.sourceEvidence()).isNotNull();
        assertThatThrownBy(() -> jobs.select("RECRUITMENT", "stale", 1)).isInstanceOf(JobsException.class);
    }

    @Test void explicitDeadlineTakesPrecedenceOverStaleReviewWindow() {
        direction();
        var now = Instant.now();
        var deadline = now.plusSeconds(86400);
        var stale = importedPosting(now.minusSeconds(8 * 86400L), now.minusSeconds(86400));
        var withDeadline = new Posting(stale.title(), stale.categoryId(), stale.directionId(), stale.company(), stale.responsibilities(),
                stale.rawJd(), stale.requirements(), stale.conditions(), stale.status(), stale.source(), stale.sourceUrl(), stale.sourceKey(),
                deadline, stale.sourceEvidence());
        catalog.save(Kind.RECRUITMENT, "deadline", 0, withDeadline);
        assertThat(catalog.list(Kind.RECRUITMENT, "", "", "", "", false, 1, 20).items()).hasSize(1);
        assertThat(catalog.publicOne(Kind.RECRUITMENT, "deadline").value().status()).isEqualTo("ACTIVE");
        assertThat(catalog.publicOne(Kind.RECRUITMENT, "deadline").value().validUntil()).isEqualTo(deadline);
    }

    @Test void foreignOrOverlongVerificationWindowsCannotPublishWithoutADeadline() {
        direction();
        assertThatThrownBy(() -> catalog.save(Kind.RECRUITMENT, "bad", 0,
                importedPosting(Instant.now(), Instant.now().plusSeconds(9 * 86400L)))).isInstanceOf(JobsException.class);
        var p = importedPosting(Instant.now(), Instant.now().plusSeconds(3600));
        var foreign = new Posting(p.title(), p.categoryId(), p.directionId(), p.company(), p.responsibilities(), p.rawJd(), p.requirements(),
                p.conditions(), p.status(), p.source(), "https://example.com/campus/post-details/?id=12186", p.sourceKey(), null, p.sourceEvidence());
        assertThatThrownBy(() -> catalog.save(Kind.RECRUITMENT, "foreign", 0, foreign)).isInstanceOf(JobsException.class);
        // Old rows without the optional metadata keep their original JSON contract.
        var legacy = mapper.readValue(mapper.writeValueAsString(posting("ACTIVE")).replace(",\"sourceEvidence\":null", ""), Posting.class);
        assertThat(legacy.sourceEvidence()).isNull();
        assertThat(legacy.title()).isEqualTo("Java 实习");
    }

    @Test void collectedDatasetHasValidPublicRelationshipsAndTraceableSummaries() throws Exception {
        var root = mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../docs/modules/jobs/data/public-jobs.json")));
        var ids = new HashSet<String>();
        for (var item : root.path("categories")) {
            String id = item.path("id").asText(); assertThat(ids.add(id)).isTrue();
            catalog.saveCategory(id, 0, mapper.treeToValue(item.path("value"), Category.class));
        }
        for (var item : root.path("profiles")) {
            String id = item.path("id").asText(); assertThat(ids.add(id)).isTrue();
            catalog.save(Kind.PROFILE, id, 0, mapper.treeToValue(item.path("value"), Posting.class));
        }
        assertThat(root.path("recruitments").size()).isGreaterThan(0);
        for (var item : root.path("recruitments")) {
            assertThat(ids.add(item.path("id").asText())).isTrue();
            var p = mapper.treeToValue(item.path("value"), Posting.class);
            // Structural validation must stay repeatable after the live snapshot's review date.
            catalog.validate(CatalogService.withStatus(p, "DRAFT"), Kind.RECRUITMENT);
            assertThat(catalog.publicOne(Kind.PROFILE, p.directionId())).isNotNull();
            assertThat(p.sourceEvidence().employmentType()).isIn("实习生", "应届生", "日常实习生");
            assertThat(p.rawJd()).contains("非完整 JD");
            assertThat(p.validUntil()).isNull();
        }
    }

    @Test void seedsAndPrivateCleanupAreIdempotent() {
        assertThat(seeds.seed()).isEqualTo(12); assertThat(seeds.seed()).isZero();
        assertThat(records.list(Kind.PROFILE, Posting.class)).allSatisfy(r -> assertThat(r.value().status()).isEqualTo("DRAFT"));
        student("alice"); jd.create("岗位要求：Java 使用经验。");
        student("bob"); var bob = jd.create("岗位要求：Java 使用经验。");
        when(accounts.currentUser()).thenReturn(new CurrentUser("admin", "admin", "ADMIN"));
        var lifecycle = new JobsDataLifecycleService(records, access); lifecycle.deleteUserData("alice"); lifecycle.deleteUserData("alice");
        assertThat(store.list(Kind.JD)).hasSize(1); assertThat(store.find(Kind.JD, bob.id())).isPresent();
    }

    @Test void httpPayloadsErrorsAndPaginationAreConsistent() throws Exception {
        direction();
        mvc.perform(get("/api/jobs/profiles")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/jobs/profiles").param("page", "0")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/jobs/admin/categories").contentType("application/json").content("{\"name\":\"\",\"parentId\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JOBS_INVALID_INPUT"));
        student("alice");
        mvc.perform(post("/api/jobs/admin/categories").contentType("application/json").content("{\"name\":\"数据\",\"parentId\":\"\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/jobs/jd-analyses").contentType("application/json").content("{\"rawText\":\"岗位要求：Java 使用经验。\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.value.status").value("DRAFT"));
    }
}
