package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ProfileServiceTest {
    private static ValidatorFactory validation;
    private MemoryRepository repository;
    private ProfileService service;
    private GuestMigrationService migrations;
    private String owner;
    @BeforeAll static void validator() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void closeValidator() { validation.close(); }
    @BeforeEach void setup() {
        owner = "fictional-account-a"; repository = new MemoryRepository();
        service = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser(owner, "fictional", "USER")), repository, validation.getValidator(), ProfileTestAccounts.WRITABLE);
        migrations = new GuestMigrationService(service, repository);
    }

    @Test void courseProjectWithoutInternshipMeetsRequiredCategories() {
        assertThat(ProfileCheck.inspect(complete()).complete()).isTrue();
        assertThat(ProfileCheck.inspect(ProfileDocument.empty()).missing()).extracting(ProfileCheck.Missing::field)
            .containsExactly("basics", "contact", "education", "preferences", "experience");
    }
    @Test void unconfirmedCandidatesNeverEnterSnapshot() {
        var imported = new PdfImportService().previewText("姓名：虚构同学\n教育背景\n示例大学\n课程项目\n选课系统\n负责前端页面");
        var document = new ProfileDocument("ignored", 0, imported.basics(), imported.experiences(), ProfileDocument.empty().preferences(), List.of());
        service.save(document, 0);
        assertThat(service.getConfirmedSnapshot(owner).facts()).isEmpty();
        assertThat(service.getConfirmedPreferences(owner).directions()).isEmpty();
    }
    @Test void savingEditingDeletingKeepsStableFactsAndHistory() {
        var first = service.save(complete(), 0);
        var snapshot = service.getConfirmedSnapshot(owner);
        var edited = withEntries(first, List.of(entry("education-1", ProfileDocument.Module.EDUCATION, "本科", true)));
        var second = service.save(edited, first.revision());
        assertThat(second.profileId()).isEqualTo(first.profileId());
        assertThat(service.getConfirmedSnapshot(owner).facts()).noneMatch(f -> f.factId().equals("project-1"));
        assertThat(service.getSnapshotAt(owner, 1)).isEqualTo(snapshot);
        assertThat(service.history(1)).isEqualTo(first);
        assertThat(service.read()).isEqualTo(second);
    }
    @Test void staleWritesAndDuplicateFactIdsAreRejected() {
        service.save(complete(), 0);
        assertThatThrownBy(() -> service.save(complete(), 0)).isInstanceOf(ProfileException.class).hasMessageContaining("资料已更新");
        var repeated = entry("same", ProfileDocument.Module.PROJECT, "课程项目", true);
        assertThatThrownBy(() -> service.save(withEntries(complete(), List.of(repeated, repeated)), 1)).hasMessageContaining("不可重复");
    }
    @Test void repeatedAgentAnswerAfterRevisionAdvanceIsIdempotent() {
        var first = service.save(complete(), 0);
        var answer = new ProfileAnswerSync.Answer("q1", "conversation-1", null, "项目结果是什么？", "完成演示");
        var saved = service.supplementAnswers(owner, first.profileId(), first.revision(), List.of(answer));
        var repeated = service.supplementAnswers(owner, first.profileId(), first.revision(), List.of(answer));
        assertThat(repeated.snapshot().revision()).isEqualTo(saved.snapshot().revision());
        assertThat(repeated.factIds()).containsExactlyElementsOf(saved.factIds());
        assertThat(service.read().experiences()).hasSize(first.experiences().size() + 1);
    }
    @Test void differentAccountsCannotReadOrChangeEachOthersData() {
        var first = service.save(complete(), 0);
        owner = "fictional-account-b";
        assertThatThrownBy(() -> service.getConfirmedSnapshot("fictional-account-a")).hasMessageContaining("其他用户");
        assertThatThrownBy(() -> service.getSnapshotAt("fictional-account-a", 1)).hasMessageContaining("其他用户");
        var second = service.save(first, 0); // A frontend profile ID is never treated as an owner ID.
        assertThat(second.profileId()).isNotEqualTo(first.profileId());
        service.deleteOwnProfile();
        owner = "fictional-account-a";
        assertThat(service.read()).isEqualTo(first);
    }
    @Test void invalidDatesAndNullEntriesDoNotPolluteSavedProfile() {
        var current = service.save(complete(), 0);
        var invalid = new ProfileDocument.Preferences(List.of("前端"), List.of(), null, "2026-02-30", null, true);
        var request = new ProfileDocument(current.profileId(), current.revision(), current.basics(), current.experiences(), invalid, List.of());
        assertThatThrownBy(() -> service.save(request, 1)).hasMessageContaining("到岗日期");
        assertThatThrownBy(() -> service.save(withEntries(current, Arrays.asList((ProfileDocument.Experience) null)), 1)).isInstanceOf(ProfileException.class);
        assertThat(service.read()).isEqualTo(current);
    }
    @Test void preferenceEmptyOptionalsStayNullAndConfirmedUpdatesReachConsumers() {
        service.save(complete(), 0);
        var preferences = new ProfileDocument.Preferences(List.of("软件测试"), List.of(), null, null, null, true);
        new PreferenceService(service).save(preferences, 1);
        assertThat(service.getConfirmedPreferences(owner)).isEqualTo(preferences);
        assertThat(service.getConfirmedPreferences(owner).internshipMonths()).isNull();
    }
    @Test void migrationPreviewNeverWritesAndRepeatedConfirmationIsIdempotent() {
        assertThat(migrations.preview(complete()).conflict()).isFalse();
        assertThat(repository.find(owner)).isEmpty();
        var request = new ProfileTransferApi.MigrationRequest("guest-key-1", 0, ProfileTransferApi.Strategy.MERGE, complete());
        var first = migrations.migrate(request);
        assertThat(migrations.migrate(request)).isEqualTo(first);
        assertThat(first.experiences()).hasSize(2);
    }
    @Test void conflictMergePreservesAccountBasicsAndPreferencesAndRemapsIdCollisions() {
        var account = service.save(complete(), 0);
        var incoming = withEntries(ProfileDocument.empty(), List.of(entry("project-1", ProfileDocument.Module.PROJECT, "不同项目", true)));
        assertThat(migrations.preview(incoming).conflict()).isTrue();
        var saved = migrations.migrate(new ProfileTransferApi.MigrationRequest("merge-key", 1, ProfileTransferApi.Strategy.MERGE, incoming));
        assertThat(saved.basics()).isEqualTo(account.basics());
        assertThat(saved.preferences()).isEqualTo(account.preferences());
        assertThat(saved.experiences()).hasSize(3);
        assertThat(saved.experiences()).extracting(ProfileDocument.Experience::factId).doesNotHaveDuplicates();
    }
    @Test void explicitReplaceRetainsHistoricalBasisAndConcurrentMigrationRejects() {
        service.save(complete(), 0);
        var previous = service.getConfirmedSnapshot(owner);
        migrations.migrate(new ProfileTransferApi.MigrationRequest("replace-key", 1, ProfileTransferApi.Strategy.REPLACE, ProfileDocument.empty()));
        assertThat(service.read().experiences()).isEmpty();
        assertThat(service.getSnapshotAt(owner, 1)).isEqualTo(previous);
        assertThatThrownBy(() -> migrations.migrate(new ProfileTransferApi.MigrationRequest("stale-key", 1, ProfileTransferApi.Strategy.MERGE, complete()))).isInstanceOf(ProfileException.class);
    }
    @Test void skillAbsenceDoesNotBecomeInabilityAndSourcesRemainUnmodified() {
        var skill = entry("skill-1", ProfileDocument.Module.SKILL, "前端", true);
        service.save(withEntries(complete(), List.of(skill)), 0);
        assertThat(service.getConfirmedSnapshot(owner).facts().getLast().originalText()).contains("mastery=UNSPECIFIED");
        assertThat(service.read().experiences().getFirst().source().excerpt()).isEmpty();
    }
    @Test void preferenceListsAreDefensivelyCopiedForHistoricalSnapshots() {
        var directions = new ArrayList<>(List.of("前端开发"));
        var preferences = new ProfileDocument.Preferences(directions, List.of(), null, null, null, true);
        directions.clear();
        assertThat(preferences.directions()).containsExactly("前端开发");
        assertThatThrownBy(() -> preferences.directions().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    static ProfileDocument complete() {
        return new ProfileDocument("client-id", 0, new ProfileDocument.Basics("虚构同学", "", "student@example.invalid", "", true),
            List.of(entry("education-1", ProfileDocument.Module.EDUCATION, "软件工程本科", true), entry("project-1", ProfileDocument.Module.PROJECT, "课程选课系统", true)),
            new ProfileDocument.Preferences(List.of("前端开发"), List.of(), null, null, null, true), List.of());
    }
    static ProfileDocument.Experience entry(String id, ProfileDocument.Module module, String title, boolean confirmed) {
        return new ProfileDocument.Experience(id, module, "", title, "", "", "", "负责前端页面，未注明技术栈。", confirmed,
            ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, ""));
    }
    static ProfileDocument withEntries(ProfileDocument source, List<ProfileDocument.Experience> entries) {
        return new ProfileDocument(source.profileId(), source.revision(), source.basics(), entries, source.preferences(), source.migrationKeys());
    }

    static class MemoryRepository implements ProfileRepository {
        final Map<String, ProfileDocument> current = new HashMap<>();
        final Map<String, Map<Long, ProfileDocument>> history = new HashMap<>();
        final Map<String, Long> generations = new HashMap<>();
        public Optional<ProfileDocument> find(String owner) { return Optional.ofNullable(current.get(owner)); }
        public Optional<ProfileDocument> findRevision(String owner, long revision) { return Optional.ofNullable(history.getOrDefault(owner, Map.of()).get(revision)); }
        public long generation(String owner) { return generations.getOrDefault(owner, 0L); }
        public synchronized ProfileDocument save(String owner, long expected, ProfileDocument document) {
            if (find(owner).map(ProfileDocument::revision).orElse(0L) != expected) throw ProfileException.conflict();
            current.put(owner, document); history.computeIfAbsent(owner, k -> new HashMap<>()).put(document.revision(), document); generations.merge(owner, 1L, Long::sum); return document;
        }
        public void delete(String owner) { current.remove(owner); history.remove(owner); generations.merge(owner, 1L, Long::sum); }
    }
}
