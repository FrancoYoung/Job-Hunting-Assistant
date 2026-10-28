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
